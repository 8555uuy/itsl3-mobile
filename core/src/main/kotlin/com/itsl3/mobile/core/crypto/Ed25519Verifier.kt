package com.itsl3.mobile.core.crypto

import java.math.BigInteger
import java.security.MessageDigest

/**
 * 纯 Kotlin BigInteger Ed25519 验签器（RFC 8032）。
 * 不依赖 Android 高版本 JCA，兼容 minSdk 26；只用于验证运行时组件清单签名，耗时约几十毫秒。
 */
object Ed25519Verifier {
    private val P: BigInteger = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19))
    private val L: BigInteger = BigInteger.ONE.shiftLeft(252).add(BigInteger("27742317777372353535851937790883648493"))
    private val D: BigInteger = BigInteger.valueOf(-121665)
        .multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P)
    private val I_SQRT: BigInteger = BigInteger.TWO.modPow(P.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4)), P)

    private data class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
    private val BASE: Point by lazy {
        val by = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
        pointFromY(by)
    }

    fun verify(message: ByteArray, signature: ByteArray, publicKeyHex: String): Boolean = runCatching {
        if (signature.size != 64) return false
        val pubBytes = publicKeyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        if (pubBytes.size != 32) return false
        val a = decodePoint(pubBytes) ?: return false
        val s = littleEndianToBigInt(signature.copyOfRange(32, 64))
        if (s >= L) return false
        val h = littleEndianToBigInt(sha512(signature.copyOfRange(0, 32) + pubBytes + message)).mod(L)
        val left = scalarMult(BASE, s)
        val right = pointAdd(scalarMult(a, h), decodePoint(signature.copyOfRange(0, 32)) ?: return false)
        return left.x.multiply(right.z).mod(P) == right.x.multiply(left.z).mod(P) &&
            left.y.multiply(right.z).mod(P) == right.y.multiply(left.z).mod(P)
    }.getOrDefault(false)

    private fun pointFromY(y: BigInteger): Point {
        val yy = y.mod(P)
        val x2 = (yy * yy - BigInteger.ONE) * (D * yy * yy + BigInteger.ONE).modInverse(P)
        var x = x2.modPow(P.add(BigInteger.valueOf(3)).divide(BigInteger.valueOf(8)), P)
        if ((x * x - x2).mod(P) != BigInteger.ZERO) x = x.multiply(I_SQRT).mod(P)
        if (x.testBit(0)) x = P.subtract(x)
        return Point(x, yy, BigInteger.ONE, x.multiply(yy).mod(P))
    }

    private fun decodePoint(bytes: ByteArray): Point? {
        if (bytes.size != 32) return null
        val sign = (bytes[31].toInt() ushr 7) and 1
        val yBytes = bytes.copyOf()
        yBytes[31] = (yBytes[31].toInt() and 0x7f).toByte()
        val y = littleEndianToBigInt(yBytes)
        if (y >= P) return null
        val yy = y.multiply(y).mod(P)
        val x2 = (yy - BigInteger.ONE) * (D * yy + BigInteger.ONE).modInverse(P)
        val x2m = x2.mod(P)
        var x = x2m.modPow(P.add(BigInteger.valueOf(3)).divide(BigInteger.valueOf(8)), P)
        if ((x * x - x2m).mod(P) != BigInteger.ZERO) x = x.multiply(I_SQRT).mod(P)
        if ((x * x - x2m).mod(P) != BigInteger.ZERO) return null
        if (x.testBit(0) != (sign == 1)) x = P.subtract(x)
        if (x.signum() == 0 && sign == 1) return null
        return Point(x, y, BigInteger.ONE, x.multiply(y).mod(P))
    }

    private fun pointAdd(p: Point, q: Point): Point {
        val a = (p.y - p.x).mod(P) * (q.y - q.x).mod(P) % P
        val b = (p.y + p.x).mod(P) * (q.y + q.x).mod(P) % P
        val c = (BigInteger.TWO * D).mod(P) * p.t.mod(P) * q.t.mod(P) % P
        val d = BigInteger.TWO * p.z.mod(P) * q.z.mod(P) % P
        val e = (b - a).mod(P)
        val f = (d - c).mod(P)
        val g = (d + c).mod(P)
        val h = (b + a).mod(P)
        return Point(e * f % P, g * h % P, f * g % P, e * h % P)
    }

    private fun scalarMult(point: Point, scalar: BigInteger): Point {
        var result = IDENTITY
        var addend = point
        var s = scalar
        while (s.signum() > 0) {
            if (s.testBit(0)) result = pointAdd(result, addend)
            addend = pointAdd(addend, addend)
            s = s.shiftRight(1)
        }
        return result
    }

    private fun sha512(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(data)

    private fun littleEndianToBigInt(bytes: ByteArray): BigInteger =
        BigInteger(1, bytes.reversedArray())
}
