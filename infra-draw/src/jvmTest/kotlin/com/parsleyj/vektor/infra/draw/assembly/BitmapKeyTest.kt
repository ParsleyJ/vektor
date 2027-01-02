package com.parsleyj.vektor.infra.draw.assembly

import com.parsleyj.vektor.document.SizedImageKey
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BitmapKeyTest {
    @Test
    fun `decoded reduced picture key reports bitmap dimensions`() {
        val width = 5000
        val height = 4000
        val bytes = ByteArrayOutputStream()
        assertTrue(actual = ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY), "png", bytes))
        val decoded = decodeImageBytes(bytes = bytes.toByteArray()).let(block = ::assertNotNull)
        val bitmapKey = assertIs<BitmapKey>(value = decoded.key)
        val sizedKey = assertIs<SizedImageKey>(value = decoded.key)

        assertEquals(expected = width, actual = decoded.width)
        assertEquals(expected = height, actual = decoded.height)
        assertTrue(actual = bitmapKey.bitmap.width < width)
        assertTrue(actual = bitmapKey.bitmap.height < height)
        assertEquals(expected = bitmapKey.bitmap.width, actual = sizedKey.pixelWidth)
        assertEquals(expected = bitmapKey.bitmap.height, actual = sizedKey.pixelHeight)
    }
}
