package dev.aaa1115910.biliapi.grpc.utils

import com.google.protobuf.Any
import io.grpc.Metadata
import io.grpc.Status
import io.grpc.StatusException
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

internal class StatusExtendsTest {
    private val detailsKey = Metadata.Key.of(
        "grpc-status-details-bin",
        Metadata.BINARY_BYTE_MARSHALLER,
    )

    @Test
    fun `non status exceptions are rethrown unchanged`() {
        val original = IllegalArgumentException("original")
        val thrown = assertFailsWith<IllegalArgumentException> { handleGrpcException(original) }
        assertSame(original, thrown)
    }

    @Test
    fun `missing details fall back to grpc status description`() {
        val original = Status.UNAVAILABLE.withDescription("backend unavailable").asException()
        val thrown = assertFailsWith<IllegalStateException> { handleGrpcException(original) }
        assertEquals("backend unavailable", thrown.message)
        assertSame(original, thrown.cause)
    }

    @Test
    fun `malformed details fall back instead of crashing`() {
        val trailers = Metadata().apply {
            put(detailsKey, byteArrayOf(0x7f, 0x01, 0x02))
        }
        val original = StatusException(Status.INTERNAL.withDescription("bad details"), trailers)
        val thrown = assertFailsWith<IllegalStateException> { handleGrpcException(original) }
        assertEquals("bad details", thrown.message)
    }

    @Test
    fun `bilibili status detail message is unpacked`() {
        val detail = bilibili.rpc.Status.newBuilder()
            .setCode(-412)
            .setMessage("风控拦截")
            .build()
        val envelope = bilibili.rpc.Status.newBuilder()
            .setCode(3)
            .setMessage("grpc failed")
            .addDetails(Any.pack(detail))
            .build()
        val trailers = Metadata().apply { put(detailsKey, envelope.toByteArray()) }
        val original = StatusException(Status.UNKNOWN.withDescription("grpc failed"), trailers)
        val thrown = assertFailsWith<IllegalStateException> { handleGrpcException(original) }
        assertEquals("风控拦截", thrown.message)
    }
}
