package io.github.gustavlindberg99.photos

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gustavlindberg99.photos.file_handle.HandleList
import io.github.gustavlindberg99.photos.mock.ByteArrayDataSource
import io.github.gustavlindberg99.photos.file_handle.UriHandle
import io.github.gustavlindberg99.photos.metadata_parser.VideoMetadataParser
import io.github.gustavlindberg99.photos.mock.StorageManagerActivityMock
import io.github.gustavlindberg99.photos.photo.Video
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.osmdroid.util.GeoPoint

/**
 * Must be an instrumented test because robolectric's implementation of MediaMetadataRetriever is just an empty placeholder.
 */
class VideoMetadataTest {
    @Test
    fun videoMetadataParserTest() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val resId = context.resources.getIdentifier("blake", "raw", context.packageName)
        val fd = context.resources.openRawResourceFd(resId)
        val metadataParser = VideoMetadataParser(fd.fileDescriptor, fd.startOffset, fd.length)
        assertEquals(1920, metadataParser.width())
        assertEquals(1080, metadataParser.height())
        assertEquals(0, metadataParser.rotation())
        assertEquals(GeoPoint(48.9798, 1.9955), metadataParser.location())
        assertEquals("20251222T084954.000Z", metadataParser.dateTime())
        assertEquals(36873L, metadataParser.duration())
    }

    @Test
    fun rotateVideoTest() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().context
        val resId = context.resources.getIdentifier("blake", "raw", context.packageName)
        val fd = context.resources.openRawResourceFd(resId)
        val metadataParser = VideoMetadataParser(fd.fileDescriptor, fd.startOffset, fd.length)
        val handle =
            UriHandle(Uri.parse("android.resource://${context.packageName}/raw/blake"))
        lateinit var activity: StorageManagerActivityMock
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activity = StorageManagerActivityMock(context)
        }
        val video = Video(
            "blake.mp4",
            "video/mp4",
            metadataParser.width()!!,
            metadataParser.height()!!,
            metadataParser.rotation(),
            metadataParser.duration()!!,
            metadataParser.location(),
            "e54dc1462fa8324704a47616b29ec4520b722b43",
            metadataParser.dateTime(),
            HandleList(localStorageHandle = handle)
        )

        val rotation = 90
        val (newInputStream, _, _) = video.edit(activity, rotation = rotation)
        val newMetadata =
            VideoMetadataParser(ByteArrayDataSource(newInputStream.use { it.readBytes() }))

        assertEquals(metadataParser.height(), newMetadata.width())
        assertEquals(metadataParser.width(), newMetadata.height())
        // Should always return 0, since the library takes care of rotation internally for videos
        assertEquals(0, newMetadata.rotation())
        assertEquals(metadataParser.location(), newMetadata.location())
        assertEquals(metadataParser.dateTime(), newMetadata.dateTime())
        assertEquals(metadataParser.duration(), newMetadata.duration())
    }

    @Test
    fun changeVideoLocationTest() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().context
        val resId = context.resources.getIdentifier("blake", "raw", context.packageName)
        val fd = context.resources.openRawResourceFd(resId)
        val metadataParser = VideoMetadataParser(fd.fileDescriptor, fd.startOffset, fd.length)
        val handle =
            UriHandle(Uri.parse("android.resource://${context.packageName}/raw/blake"))
        lateinit var activity: StorageManagerActivityMock
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            activity = StorageManagerActivityMock(context)
        }
        val video = Video(
            "blake.mp4",
            "video/mp4",
            metadataParser.width()!!,
            metadataParser.height()!!,
            metadataParser.rotation(),
            metadataParser.duration()!!,
            metadataParser.location(),
            "e54dc1462fa8324704a47616b29ec4520b722b43",
            metadataParser.dateTime(),
            HandleList(localStorageHandle = handle)
        )

        val newLocation = GeoPoint(39.74, -104.99)
        val (newInputStream, _, _) = video.edit(activity, location = newLocation)
        val newMetadata =
            VideoMetadataParser(ByteArrayDataSource(newInputStream.use { it.readBytes() }))

        assertEquals(metadataParser.width(), newMetadata.width())
        assertEquals(metadataParser.height(), newMetadata.height())
        assertEquals(metadataParser.rotation(), newMetadata.rotation())
        assertEquals(newLocation, newMetadata.location())
        assertEquals(metadataParser.dateTime(), newMetadata.dateTime())
        assertEquals(metadataParser.duration(), newMetadata.duration())
    }
}