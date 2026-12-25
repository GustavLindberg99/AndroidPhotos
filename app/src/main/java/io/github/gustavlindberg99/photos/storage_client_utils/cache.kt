package io.github.gustavlindberg99.photos.storage_client_utils

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.core.net.toUri
import com.github.gustavlindberg99.androidsuspendutils.useWithContext
import io.github.gustavlindberg99.photos.BuildConfig
import io.github.gustavlindberg99.photos.activity.StorageManagerActivity
import io.github.gustavlindberg99.photos.file_handle.FileHandle
import io.github.gustavlindberg99.photos.file_handle.UriHandle
import io.github.gustavlindberg99.photos.metadata_parser.MetadataParser
import io.github.gustavlindberg99.photos.metadata_parser.PhotoMetadataParser
import io.github.gustavlindberg99.photos.metadata_parser.VideoMetadataParser
import io.github.gustavlindberg99.photos.photo.Media
import io.github.gustavlindberg99.photos.photo.Photo
import io.github.gustavlindberg99.photos.photo.Video
import io.github.gustavlindberg99.photos.data_source.FileHandleMediaDataSource
import io.github.gustavlindberg99.photos.file_handle.HandleList
import io.github.gustavlindberg99.photos.utils.readThumbnailBitmapFromInputStream
import io.github.gustavlindberg99.photos.utils.rotate
import io.github.gustavlindberg99.photos.utils.toJsonObjectList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.HashingSink
import okio.blackholeSink
import okio.buffer
import okio.source
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.osmdroid.util.GeoPoint
import java.io.IOException
import java.io.InputStream
import java.util.SortedSet
import kotlin.apply

private const val VERSION = "version"
private const val DATA = "data"
private const val WIDTH = "width"
private const val HEIGHT = "height"
private const val ROTATION = "rotation"
private const val LATITUDE = "latitude"
private const val LONGITUDE = "longitude"
private const val DATE_TIME = "dateTime"
private const val TIMEZONE = "timezone"
private const val DURATION = "duration"

private const val THUMBNAILS_DIR = "thumbnails"
private const val METADATA_DIR = "metadata"
private const val PHOTOS_FILE = "photos.json"

/**
 * Gets the URI of the cached thumbnail using its SHA1. If the thumbnail isn't cached yet, downloads the entire photo from the given URI (or uses the provided bytes) and caches the thumbnail.
 *
 * Since the SHA1 is (in practice) unique for each possible photo with each possible metadata, this cache does not have to be invalidated.
 *
 * @param context           The context of the application.
 * @param sha1              The SHA1 checksum of the photo, used as a key for the cache.
 * @param handle            The handle of the photo.
 * @param rotation          The rotation of the photo.
 * @param metadataParser    The metadata parser of the photo.
 *
 * @return The URI of the cached thumbnail, or null if the given URIs point to an invalid photo.
 */
public suspend fun getCachedThumbnailBySha1(
    context: StorageManagerActivity,
    sha1: String,
    handle: FileHandle,
    rotation: Int,
    metadataParser: MetadataParser?
): Uri? {
    val thumbnailFile = context.cacheDir.resolve("$THUMBNAILS_DIR/$sha1")

    if (!thumbnailFile.exists()) {
        val unrotatedThumbnail = metadataParser?.thumbnail()
            ?: readThumbnailBitmapFromInputStream(handle.getInputStream(context))
            ?: return null
        val thumbnail = unrotatedThumbnail.rotate(rotation)

        // Cache thumbnail
        thumbnailFile.parentFile?.mkdirs()
        thumbnailFile.outputStream().useWithContext(Dispatchers.IO) { outputStream ->
            thumbnail.compress(Bitmap.CompressFormat.JPEG, 90, outputStream)
        }
    }
    return thumbnailFile.toUri()
}

/**
 * Creates a Photo object using information cached using its SHA1. If the photo isn't cached yet, downloads the entire photo from the given handle and caches it.
 *
 * Since the SHA1 is (in practice) unique for each possible photo with each possible metadata, this cache does not have to be invalidated.
 *
 * @param context   The context of the application.
 * @param fileName  The filename of the photo. Only used for constructing the Photo object, does not participate in caching.
 * @param mimeType  The MIME type of the photo. Only used for constructing the Photo object, does not participate in caching.
 * @param sha1      The SHA1 checksum of the photo, used as a key for the cache.
 * @param handles   A map with storage client types as keys, and the handle for that storage client as values.
 *
 * @return The photo, or null if the given handles point to an invalid photo.
 */
public suspend fun getCachedPhotoBySha1(
    context: StorageManagerActivity,
    fileName: String,
    mimeType: String,
    sha1: String,
    handles: HandleList
): Media? {
    val metadataFile = context.cacheDir.resolve("$METADATA_DIR/$sha1.json")

    if (metadataFile.exists()) {
        val json = withContext(Dispatchers.IO) { JSONObject(metadataFile.readText()) }
        val width = json.getInt(WIDTH)
        val height = json.getInt(HEIGHT)

        // If the cache was created by an old version of the app, the rotation wasn't set. In that case, invalidate the cache and fetch everything again.
        if (json.has(ROTATION)) {
            val rotation = json.getInt(ROTATION)
            val location = try {
                GeoPoint(json.getDouble(LATITUDE), json.getDouble(LONGITUDE))
            }
            catch (_: JSONException) {
                null
            }
            val dateTime = try {
                json.getString(DATE_TIME)
            }
            catch (_: JSONException) {
                null
            }
            val timezone = try {
                json.getString(TIMEZONE)
            }
            catch (_: JSONException) {
                null
            }
            val duration = try {
                json.getLong(DURATION)
            }
            catch (_: JSONException) {
                null
            }

            if (duration != null) {
                return Video(
                    fileName,
                    mimeType,
                    width,
                    height,
                    rotation,
                    duration,
                    location,
                    sha1,
                    dateTime,
                    handles
                )
            }
            else {
                return Photo(
                    fileName,
                    mimeType,
                    width,
                    height,
                    rotation,
                    location,
                    sha1,
                    dateTime,
                    timezone,
                    handles
                )
            }
        }
    }

    // Extract EXIF data
    val isVideo = mimeType.startsWith("video/")
    val mainHandle = handles.preferredHandle()
    val metadataParser = try {
        if (mainHandle is UriHandle && mainHandle.isLocal()) {
            // For local files, reading from the file descriptor is the most efficient way, but the file descriptor can't be closed while the ExifInterface object is still in use.
            // Reading the bytes like for the remote files would also work, but would be much less efficient.
            val fd = context.contentResolver.openFileDescriptor(mainHandle.uri(), "r")
            fd?.useWithContext(Dispatchers.IO) {
                if (isVideo) VideoMetadataParser(it) else PhotoMetadataParser(it)
            } ?: throw IOException("Failed to open file descriptor")
        }
        else if (isVideo) {
            val size = mainHandle.getSize(context)
            withContext(Dispatchers.IO) {
                VideoMetadataParser(FileHandleMediaDataSource(context, mainHandle, size))
            }
        }
        else {
            // For remote files, reading the bytes and then parsing them separately is the only reliable way of getting the EXIF data. Reading directly from the input stream would risk causing hangs.
            // This can however be made more efficient by limiting the range.
            val bytes = mainHandle.getInputStream(context, 0L..131071L)
                .useWithContext(Dispatchers.IO) { it.readBytes() }
            PhotoMetadataParser(bytes)
        }
    }
    catch (_: IOException) {
        return null
    }

    val width = metadataParser.width() ?: return null
    val height = metadataParser.height() ?: return null
    val rotation = metadataParser.rotation()
    val location = metadataParser.location()
    val dateTime = metadataParser.dateTime()

    // Cache thumbnail here for performance reasons
    getCachedThumbnailBySha1(context, sha1, mainHandle, rotation, metadataParser)

    // Cache metadata
    val json = JSONObject().apply {
        put(WIDTH, width)
        put(HEIGHT, height)
        put(ROTATION, rotation)
        if (location != null) {
            put(LATITUDE, location.latitude)
            put(LONGITUDE, location.longitude)
        }
        if (dateTime != null) {
            put(DATE_TIME, dateTime)
        }
    }

    val result: Media
    when (metadataParser) {
        is PhotoMetadataParser -> {
            val timezone = metadataParser.timezone()
            if (timezone != null) {
                json.put(TIMEZONE, timezone)
            }

            result = Photo(
                fileName,
                mimeType,
                width,
                height,
                rotation,
                location,
                sha1,
                dateTime,
                timezone,
                handles
            )
        }

        is VideoMetadataParser -> {
            val duration = metadataParser.duration() ?: return null
            json.put(DURATION, duration)

            result = Video(
                fileName,
                mimeType,
                width,
                height,
                rotation,
                duration,
                location,
                sha1,
                dateTime,
                handles
            )
        }
    }

    metadataFile.parentFile?.mkdirs()
    metadataFile.outputStream().useWithContext(Dispatchers.IO) { outputStream ->
        outputStream.write(json.toString().toByteArray(Charsets.UTF_8))
    }

    return result
}

/**
 * Gets the SHA1 of the given photo, and caches it if it isn't already cached. The cache is needed because otherwise an HTTP request would be needed to get the SHA1 of the photo. Usually a cheap HTTP request if the server can produce the SHA1 directly, but that can still be expensive if we need the SHA1s of many photos at once.
 *
 * @param context       The context of the application.
 * @param key           The key to use for the cache, often a non-SHA1 hash.
 * @param inputStream   A lambda returning an input stream for the photo. Needs to be a lambda so that the input stream doesn't get opened if the SHA1 is already cached.
 *
 * @return The SHA1 of the given photo.
 */
public suspend fun getCachedSha1(
    context: Context,
    key: String,
    inputStream: suspend () -> InputStream
): String {
    val cacheFile = context.cacheDir.resolve("$METADATA_DIR/$key.json")
    if (cacheFile.exists()) {
        // If the SHA1 is already cached, return it
        return cacheFile.readText(Charsets.UTF_8)
    }
    else {
        // If the SHA1 can't be calculated server side, download the entire photo and calculate the SHA1 ourselves
        val sha1Sink = HashingSink.sha1(blackholeSink())
        inputStream().useWithContext(Dispatchers.IO) { it.source().buffer().readAll(sha1Sink) }
        val sha1 = sha1Sink.hash.hex()

        // Cache the SHA1 and return it
        cacheFile.writeText(sha1, Charsets.UTF_8)
        return sha1
    }
}

/**
 * Caches the given set of photos.
 *
 * @param context   The context of the application.
 * @param allPhotos The photos to cache.
 */
public suspend fun setCachedPhotos(context: Context, allPhotos: Set<Media>) {
    val file = context.cacheDir.resolve(PHOTOS_FILE)
    val jsonData = JSONArray(allPhotos.map { it.toJson() })
    val json = JSONObject().apply {
        put(VERSION, BuildConfig.VERSION_CODE)
        put(DATA, jsonData)
    }
    file.outputStream().useWithContext(Dispatchers.IO) { outputStream ->
        outputStream.write(json.toString().toByteArray(Charsets.UTF_8))
    }
}

/**
 * Gets the photos cached by setCachedPhotos.
 *
 * @param context   The context of the application.
 *
 * @return The photos.
 */
public suspend fun getCachedPhotos(
    context: Context
): SortedSet<Media> = withContext(Dispatchers.IO) {
    try {
        val file = context.cacheDir.resolve(PHOTOS_FILE)
        val json = JSONObject(file.readText())
        val jsonData = json.getJSONArray(DATA)
        // Make sure they're sorted so that they show up in the correct order in time when opening the app.
        // While the main activity takes care of sorting the thumbnails in space, it looks weird if they appear in the wrong order timewise.
        return@withContext jsonData.toJsonObjectList()
            .map { Media.fromJson(it) }
            .filter { !it.handles.isEmpty() }
            .toSortedSet()
    }
    catch (_: IOException) {
        // This is normal if the cache is empty
        return@withContext sortedSetOf()
    }
    catch (e: JSONException) {
        Log.e("cache", e.message, e)
        return@withContext sortedSetOf()
    }
    catch (e: ClassNotFoundException) {
        Log.e("cache", e.message, e)
        return@withContext sortedSetOf()
    }
}