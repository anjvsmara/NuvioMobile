package com.nuvio.app.features.downloads

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadFileExtensionTest {
    @Test
    fun urlFileExtensionTakesPriorityAndIgnoresQueryAndFragment() {
        assertEquals("mkv", downloadFileExtension("https://media.example.com/video.MKV?token=ignored#fragment", "file.mp4"))
        assertEquals("ts", downloadFileExtension("https://media.example.com/a.ts", null))
    }

    @Test
    fun extensionlessEndpointsUseFilenameHint() {
        assertEquals("webm", downloadFileExtension("https://media.example.com/Items/42/Download", "Episode.WEBM"))
        assertEquals("m4v", downloadFileExtension("https://media.example.com/dir.mkv/Download", "folder\\episode.m4v"))
    }

    @Test
    fun hostnameDirectoryAndQueryAreNotFileExtensions() {
        assertEquals("mp4", downloadFileExtension("https://media.example.com", null))
        assertEquals("mp4", downloadFileExtension("https://media.example.com/Download?name=wrong.mkv", null))
        assertEquals("mp4", downloadFileExtension("https://media.example.com/dir.mkv/Download", null))
    }

    @Test
    fun invalidHintsUseExistingMp4Fallback() {
        assertEquals("mp4", downloadFileExtension("https://media.example.com/Download", "../bad.m3u8"))
        assertEquals("mp4", downloadFileExtension("https://media.example.com/Download", "episode.éxt"))
        assertEquals("mp4", downloadFileExtension("https://media.example.com/Download", "filename"))
        assertEquals("mp4", downloadFileExtension("https://media.example.com/Download", "episode.bad/ext"))
    }
}
