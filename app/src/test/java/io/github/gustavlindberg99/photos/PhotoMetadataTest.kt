package io.github.gustavlindberg99.photos

import io.github.gustavlindberg99.photos.metadata_parser.PhotoMetadataParser
import io.github.gustavlindberg99.photos.mock.StorageManagerActivityMock
import io.github.gustavlindberg99.photos.mock.FileHandleMock
import io.github.gustavlindberg99.photos.mock.StorageClientMock.Companion.HandleList
import io.github.gustavlindberg99.photos.photo.Photo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.osmdroid.util.GeoPoint
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.intArrayOf

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhotoMetadataTest {
    @Test
    fun photoMetadataParserTest() {
        val inputStream = this.javaClass.classLoader!!.getResourceAsStream("blake.jpg")
        val bytes = inputStream!!.use { it.readBytes() }
        val metadataParser = PhotoMetadataParser(bytes)
        assertEquals(3120, metadataParser.width())
        assertEquals(4160, metadataParser.height())
        assertEquals(0, metadataParser.rotation())
        assertEquals(GeoPoint(48.9796501, 1.9955147), metadataParser.location())
        assertEquals("2021:07:06 13:53:29", metadataParser.dateTime())
        assertEquals("+02:00", metadataParser.timezone())
    }

    @Test
    fun rotatePhotoTest() = runBlocking {
        val inputStream = this.javaClass.classLoader!!.getResourceAsStream("blake.jpg")
        val bytes = inputStream!!.use { it.readBytes() }
        val metadataParser = PhotoMetadataParser(bytes)
        val handle = FileHandleMock("blake.jpg")
        val context = StorageManagerActivityMock()
        val photo = Photo(
            "blake.jpg",
            "image/jpeg",
            metadataParser.width()!!,
            metadataParser.height()!!,
            metadataParser.rotation(),
            metadataParser.location(),
            "5d22e5a99daf5a2683b845b43959feb52bfbec14",
            metadataParser.dateTime(),
            metadataParser.timezone(),
            HandleList(mockHandle = handle)
        )

        val rotation = 90
        val (newInputStream, _, _) = photo.edit(context, rotation = rotation)
        val newMetadata = PhotoMetadataParser(newInputStream.use { it.readBytes() })

        assertEquals(metadataParser.height(), newMetadata.width())
        assertEquals(metadataParser.width(), newMetadata.height())
        assertEquals(metadataParser.rotation() + rotation, newMetadata.rotation())
        assertEquals(metadataParser.location(), newMetadata.location())
        assertEquals(metadataParser.dateTime(), newMetadata.dateTime())
        assertEquals(metadataParser.timezone(), newMetadata.timezone())
    }

    @Test
    fun changePhotoLocationTest() = runBlocking {
        val inputStream = this.javaClass.classLoader!!.getResourceAsStream("blake.jpg")
        val bytes = inputStream!!.use { it.readBytes() }
        val metadataParser = PhotoMetadataParser(bytes)
        val handle = FileHandleMock("blake.jpg")
        val context = StorageManagerActivityMock()
        val photo = Photo(
            "blake.jpg",
            "image/jpeg",
            metadataParser.width()!!,
            metadataParser.height()!!,
            metadataParser.rotation(),
            metadataParser.location(),
            "5d22e5a99daf5a2683b845b43959feb52bfbec14",
            metadataParser.dateTime(),
            metadataParser.timezone(),
            HandleList(mockHandle = handle)
        )

        val newLocation = GeoPoint(39.74, -104.99)
        val (newInputStream, _, _) = photo.edit(context, location = newLocation)
        val editedMetadata = PhotoMetadataParser(newInputStream.use { it.readBytes() })

        assertEquals(metadataParser.width(), editedMetadata.width())
        assertEquals(metadataParser.height(), editedMetadata.height())
        assertEquals(metadataParser.rotation(), editedMetadata.rotation())
        assertEquals(newLocation, editedMetadata.location())
        assertEquals(metadataParser.dateTime(), editedMetadata.dateTime())
        assertEquals(metadataParser.timezone(), editedMetadata.timezone())
    }

    @Test
    fun changePhotoTimezoneTest() = runBlocking {
        val inputStream = this.javaClass.classLoader!!.getResourceAsStream("blake.jpg")
        val bytes = inputStream!!.use { it.readBytes() }
        val metadataParser = PhotoMetadataParser(bytes)
        val handle = FileHandleMock("blake.jpg")
        val context = StorageManagerActivityMock()
        val photo = Photo(
            "blake.jpg",
            "image/jpeg",
            metadataParser.width()!!,
            metadataParser.height()!!,
            metadataParser.rotation(),
            metadataParser.location(),
            "5d22e5a99daf5a2683b845b43959feb52bfbec14",
            metadataParser.dateTime(),
            metadataParser.timezone(),
            HandleList(mockHandle = handle)
        )

        val newTimezone = "-06:00"
        val (newInputStream, _, _) = photo.edit(context, timezone = newTimezone)
        val editedMetadata = PhotoMetadataParser(newInputStream.use { it.readBytes() })

        assertEquals(metadataParser.width(), editedMetadata.width())
        assertEquals(metadataParser.height(), editedMetadata.height())
        assertEquals(metadataParser.rotation(), editedMetadata.rotation())
        assertEquals(metadataParser.location(), editedMetadata.location())
        assertEquals(metadataParser.dateTime(), editedMetadata.dateTime())
        assertEquals(newTimezone, editedMetadata.timezone())
    }
}