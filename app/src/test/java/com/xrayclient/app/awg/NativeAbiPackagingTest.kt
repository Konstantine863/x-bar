package com.xrayclient.app.awg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile

class NativeAbiPackagingTest {
    @Test
    fun awgBridgeShipsNativeLibrariesForPhoneEmulatorAndArm32Boxes() {
        val aar = listOf(File("libs/awg.aar"), File("app/libs/awg.aar")).first { it.isFile }
        val entries = ZipFile(aar).use { zip -> zip.entries().asSequence().associate { it.name to zip.getEntry(it.name).size } }
        for (abi in listOf("armeabi-v7a", "arm64-v8a", "x86_64")) {
            val path = "jni/$abi/libawg.so"
            assertTrue("В awg.aar нет нативной библиотеки для $abi", (entries[path] ?: 0L) > 0L)
        }
        assertTrue("Ручной класс Awg должен оставаться в исходниках, classes.jar не нужен", "classes.jar" !in entries)
        assertEquals("gomobile libgojni.so не должен попадать в awg.aar", 0, entries.keys.count { it.endsWith("/libgojni.so") })
    }
}
