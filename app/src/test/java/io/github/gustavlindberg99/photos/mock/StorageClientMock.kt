package io.github.gustavlindberg99.photos.mock

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import com.github.gustavlindberg99.androidsuspendutils.flow
import io.github.gustavlindberg99.photos.file_handle.HandleList
import io.github.gustavlindberg99.photos.photo.Media
import io.github.gustavlindberg99.photos.photo.Photo
import io.github.gustavlindberg99.photos.storage_client.StorageClient
import io.github.gustavlindberg99.photos.storage_client_utils.PhotoManager
import kotlinx.coroutines.delay
import java.io.InputStream
import kotlin.time.Duration.Companion.milliseconds

class StorageClientMock(private val _context: Context) : StorageClient {
    public class TestException : Exception()

    public val photos = mutableMapOf<FileHandleMock, Media>()
    public var networkDown = false

    public override val name = "Test"

    public override fun equals(other: Any?): Boolean {
        return other is StorageClientMock
    }

    public override fun hashCode(): Int {
        return StorageClientMock::class::qualifiedName.hashCode()
    }

    public override fun getAllPhotos() = flow {
        for (photo in this.photos.values) {
            it.emit(photo)
        }
    }

    public override suspend fun allPhotoHandles(): Set<FileHandleMock> {
        return this.photos.keys
    }

    public override suspend fun save(photo: Media, progressListener: (Int) -> Unit) {
        delay(100.milliseconds)    // Simulate network latencies

        if (this.networkDown) {
            throw TestException()
        }

        val handle = FileHandleMock(photo.fileName)
        this.photos[handle] = photo
        photo.handles.mockHandle = handle
        PhotoManager.update(this._context, photo)
    }

    public override suspend fun overwrite(
        oldPhoto: Media,
        newInputStream: InputStream,
        newSize: Long,
        newSha1: String
    ): Media {
        delay(100.milliseconds)    // Simulate network latencies

        if (this.networkDown) {
            throw TestException()
        }

        val handle = this.photos.filterValues { it == oldPhoto }.keys.first()
        val newPhoto = Photo(
            oldPhoto.fileName,
            oldPhoto.mimeType,
            oldPhoto.width,
            oldPhoto.height,
            0,
            oldPhoto.location,
            newSha1,
            null,
            null,
            HandleList(mockHandle = handle)
        )
        PhotoManager.update(this._context, oldPhoto)
        val updatedPhoto = PhotoManager.update(this._context, newPhoto)
        this.photos[handle] = updatedPhoto
        return updatedPhoto
    }

    public override suspend fun delete(photo: Media) {
        delay(100.milliseconds)    // Simulate network latencies

        if (this.networkDown) {
            throw TestException()
        }

        this.photos[FileHandleMock(photo.fileName)] = photo
        photo.handles.mockHandle = null
        PhotoManager.update(this._context, photo)
    }

    public override suspend fun dataFactory(context: Context): DataSource.Factory {
        return DefaultDataSource.Factory(context)
    }

    companion object{
        public var HandleList.mockHandle: FileHandleMock?
            get() = this.getHandle(StorageClientMock::class) as FileHandleMock?
            set(value) = this.setHandle(StorageClientMock::class, value)

        public fun HandleList(mockHandle: FileHandleMock?): HandleList {
            val result = HandleList()
            result.mockHandle = mockHandle
            return result
        }
    }
}