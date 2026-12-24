package io.github.gustavlindberg99.photos.storage_client_utils

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.github.gustavlindberg99.androidsuspendutils.async
import com.github.gustavlindberg99.androidsuspendutils.launch
import com.github.gustavlindberg99.androidsuspendutils.withContext
import io.github.gustavlindberg99.photos.R
import io.github.gustavlindberg99.photos.activity.StorageManagerActivity
import io.github.gustavlindberg99.photos.photo.Media
import io.github.gustavlindberg99.photos.storage_client.LocalStorageClient
import io.github.gustavlindberg99.photos.storage_client.StorageClient
import io.github.gustavlindberg99.photos.utils.addToStringSet
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.yield
import kotlin.reflect.KClass

object PhotoManager {
    private var _allPhotos: MutableSet<Media>? = null
    private var _getCachedPhotosPromise: Deferred<MutableSet<Media>>? = null

    private val _photoAdded = MutableSharedFlow<Media>()
    private val _photoRemoved = MutableSharedFlow<Media>()

    /**
     * Resets the photo manager by clearing all photos.
     */
    @VisibleForTesting
    fun reset() {
        this._allPhotos = mutableSetOf()
    }

    /**
     * Gets all photos.
     */
    public suspend fun allPhotos(context: Context): Set<Media> {
        var allPhotos = this._allPhotos
        if (allPhotos == null) {
            val promise = this._getCachedPhotosPromise
                ?: UploadManager.lifecycleScope.async { getCachedPhotos(context) }
            this._getCachedPhotosPromise = promise
            allPhotos = promise.await()
        }
        this._allPhotos = allPhotos
        return allPhotos
    }

    /**
     * Sets a listener that will be called whenever a photo is added. If photos are already present when this function is called, the callback will be called immediately on those photos.
     *
     * @param context   The context to use.
     * @param listener  The listener to set. The listener will be called with the photo being added and its new index as parameters.
     */
    public fun setPhotoAddedListener(context: ComponentActivity, listener: (Media) -> Unit) {
        this.setPhotoAddedListener(context, context, listener)
    }

    /**
     * Sets a listener that will be called whenever a photo is added. If photos are already present when this function is called, the callback will be called immediately on those photos.
     *
     * @param context           The context to use.
     * @param lifecycleOwner    The lifecycle owner to use.
     * @param listener          The listener to set. The listener will be called with the photo being added and its new index as parameters.
     */
    public fun setPhotoAddedListener(
        context: Context,
        lifecycleOwner: LifecycleOwner,
        listener: (Media) -> Unit
    ) {
        val seen = mutableSetOf<Media>()

        // Run the callback on existing photos
        lifecycleOwner.lifecycleScope.launch {
            val allPhotos = this.allPhotos(context)
            for (photo in allPhotos) {
                if (photo in allPhotos && seen.add(photo)) {
                    listener(photo)
                }
            }
        }

        // Run the callback on photos that will be added in the future
        lifecycleOwner.lifecycleScope.launch {
            this._photoAdded.asSharedFlow().collect { photo ->
                if (seen.add(photo)) {
                    listener(photo)
                }
            }
        }

        // Remove from seen if the photo is removed, so it can be added again if needed
        lifecycleOwner.lifecycleScope.launch {
            _photoRemoved.asSharedFlow().collect { seen.remove(it) }
        }
    }

    /**
     * Sets a listener that will be called whenever a photo is removed.
     *
     * @param listener  The listener to set. The listener will be called with the photo being removed and its old index as parameters.
     */
    public fun setPhotoRemovedListener(context: LifecycleOwner, listener: (Media) -> Unit) {
        context.lifecycleScope.launch {
            this._photoRemoved.asSharedFlow().collect { listener(it) }
        }
    }

    /**
     * Updates the given photo in the list of all photos, i.e. adds it if it doesn't exist yet, updates the URIs if the one that exists doesn't have all URIs, and deletes it if it doesn't have any URIs.
     *
     * @param photo         The photo to update.
     * @param updateCache   True to update the cache, false to not.
     * @param delete        True to remove handles when merging photos instead of adding them.
     *
     * @return The updated photo, either the existing one if it already exists, or the new one if it doesn't.
     */
    public suspend fun update(
        context: Context,
        photo: Media,
        updateCache: Boolean = true,
        delete: Boolean = false
    ): Media {
        // Create a copy to make sure it's not modified on another thread
        val allPhotos = this.allPhotos(context).toList()

        val collidingPhotos = withContext(Dispatchers.IO) {
            allPhotos.filter {
                it != photo && !it.handles.isDisjoint(photo.handles)
            }
        }
        for (collidingPhoto in collidingPhotos) {
            // If an existing photo has the same handle but a different SHA1, it has been updated on the server, so delete this handle from it
            collidingPhoto.handles.makeDisjoint(photo.handles)
            this.update(context, collidingPhoto, updateCache = false, delete = true)
        }

        val result: Media
        if (photo.handles.isEmpty()) {
            this._allPhotos?.remove(photo)
            this._photoRemoved.emit(photo)
            result = photo
        }
        else {
            val existingPhoto = withContext(Dispatchers.IO) { allPhotos.find { it == photo } }
            if (existingPhoto == null) {
                this._allPhotos?.add(photo)
                this._photoAdded.emit(photo)
                result = photo
            }
            else {
                if (delete) {
                    existingPhoto.handles.removeExtraHandles(photo.handles)
                }
                else {
                    existingPhoto.handles.mergeHandlesWith(photo.handles)
                }
                result = existingPhoto
            }
        }
        if (updateCache) {
            setCachedPhotos(context, this.allPhotos(context))
        }
        return result
    }

    /**
     * Gets the updated photo. Useful if the original [Media] object has been stored for a long time and might have changed since.
     *
     * @param photo     The photo to get the updated version of.
     */
    public fun getUpdated(photo: Media): Media {
        return this._allPhotos?.find { it == photo } ?: photo
    }

    /**
     * Removes the given client's URIs from all photos, and deletes the photo if no other client has that photo.
     *
     * @param context   The context to use.
     * @param client    The client to remove.
     */
    public suspend fun removeClient(context: Context, client: KClass<out StorageClient>) {
        for (photo in this.allPhotos(context).toList()) {
            photo.handles.removeHandle(client)
            this.update(context, photo, updateCache = false)
        }
        setCachedPhotos(context, this.allPhotos(context))
    }

    /**
     * Gets the photo at the given index.
     *
     * @param index     The index of the photo to get.
     *
     * @return The photo at the given index.
     *
     * @throws IndexOutOfBoundsException If the index is out of bounds.
     */
    public fun photoFromIndex(index: Int): Media {
        return this._allPhotos?.elementAt(index)
            ?: throw IndexOutOfBoundsException("Getting photo from index before photos have been loaded")
    }

    /**
     * Gets the index of the given photo.
     *
     * @param photo     The photo to get the index of.
     *
     * @return The index of the given photo, or -1 if the photo is not in the list.
     *
     * @throws NoSuchElementException If the photo is not in the list.
     */
    public fun indexFromPhoto(photo: Media): Int {
        val allPhotos = this._allPhotos
        val index = allPhotos?.indexOf(photo) ?: -1
        if (index == -1) {
            throw NoSuchElementException("Photo is not in the list")
        }
        return index
    }

    /**
     * Gets the number of photos.
     *
     * @return The number of photos.
     */
    public fun numberOfPhotos(): Int {
        return this._allPhotos?.size ?: 0
    }

    /**
     * Syncs the photos from the given client by adding new photos to the local list and deleting photos that no longer exist. Returns when the photos have been synced.
     *
     * @param context   The context to use.
     * @param client    The client to sync from.
     *
     * @throws Exception If the photos could not be synced.
     */
    public suspend fun syncPhotos(context: StorageManagerActivity, client: StorageClient) {
        // Delete photos that no longer exist
        val photos = this.allPhotos(context).toList()
        val allPhotoHandles = client.allPhotoHandles()
        for (photo in photos) {
            val handle = photo.handles.getHandle(client::class) ?: continue
            if (!allPhotoHandles.contains(handle)) {
                photo.handles.removeHandle(client::class)
            }
            this.update(context, photo, updateCache = false)
        }

        // Add new photos
        client.getAllPhotos().collect { photo ->
            try {
                this.update(context, photo, updateCache = false)
                if (client is LocalStorageClient) {
                    // Auto-upload photo if needed
                    UploadManager.lifecycleScope.launch {
                        for (targetClient in context.storageClients()) {
                            val preferences: SharedPreferences
                            try {
                                preferences =
                                    UploadManager.autoUploadPreferences(context, targetClient)
                                        ?: continue
                                if (!this.shouldAutoUpload(preferences, targetClient, photo)) {
                                    continue
                                }
                            }
                            catch (e: Exception) {
                                Log.w(this.javaClass.name, e.message, e)
                                continue
                            }

                            try {
                                UploadManager.save(targetClient, photo)
                                preferences.addToStringSet(
                                    StorageClient.Companion.IGNORED_PHOTOS_FOR_AUTOMATIC_UPLOAD,
                                    photo.sha1
                                )
                            }
                            catch (e: Exception) {
                                Log.w(this.javaClass.name, e.message, e)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.autoUploadFailed, photo.fileName),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }
                yield()
            }
            catch (e: Exception) {
                // Catch the exception since throwing out of `collect` causes it to hang
                Log.e(this.javaClass.name, e.message, e)
            }
        }

        // Update the cache
        setCachedPhotos(context, this.allPhotos(context))
    }

    /**
     * Checks if the given photo should be uploaded to the given client.
     *
     * @param preferences   The preferences to use.
     * @param client        The client to check.
     * @param photo         The photo to check.
     *
     * @return True if the photo should be uploaded, false otherwise.
     *
     * @throws Exception If it could not be determined whether the photo should be uploaded.
     */
    private fun shouldAutoUpload(
        preferences: SharedPreferences,
        client: StorageClient,
        photo: Media
    ): Boolean {
        // If auto upload is disabled, skip
        val autoUpload = preferences.getBoolean(
            StorageClient.Companion.AUTOMATIC_UPLOAD,
            false
        )
        if (!autoUpload) {
            return false
        }

        // If the photo is already on the client, skip
        if (photo.handles.getHandle(client::class) != null) {
            return false
        }

        // If the photo is in the ignore list, skip
        val ignoreList = preferences.getStringSet(
            StorageClient.Companion.IGNORED_PHOTOS_FOR_AUTOMATIC_UPLOAD,
            null
        )?.toSet() ?: emptySet()
        return photo.sha1 !in ignoreList
    }
}