package io.github.gustavlindberg99.photos.utils

import okio.HashingSink
import okio.blackholeSink
import okio.buffer
import okio.source
import java.io.InputStream

/**
 * Gets the SHA1 of this input stream. Consumes the input stream, but does not close it.
 *
 * @return The SHA1 of the input stream.
 */
public fun InputStream.sha1(): String {
    val sha1 = HashingSink.sha1(blackholeSink())
    this.source().buffer().readAll(sha1)
    return sha1.hash.hex()
}