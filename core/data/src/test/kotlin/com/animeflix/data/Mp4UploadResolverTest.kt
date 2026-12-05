package com.animeflix.data

import org.junit.Assert.*
import org.junit.Test

class Mp4UploadResolverTest {
    @Test fun readsVjs10VideoWithoutExecutingJavascript() {
        val url = "https://a2.mp4upload.com:183/d/example/video.mp4?token=one&expires=two"
        val html = """<script type="module" src="/player/vjs10/player.js?4"></script>
            <video src="https://ads.mp4upload.com/ad.mp4"></video>
            <video-player id="m4p"><media-container data-code="s6uf19a9z63x">
            <video src="${url.replace("&", "&amp;")}" preload="metadata" playsinline></video>
            </media-container></video-player>"""
        assertEquals(url, Mp4UploadResolver.parse(html))
    }
    @Test fun readsSourceChildAndRejectsUntrustedNewPlayerSources() {
        val url = "https://a2.mp4upload.com:183/d/example/video.mp4"
        assertEquals(url, Mp4UploadResolver.parse("""<video-player id="m4p"><video><source src="$url" type="video/mp4"></video></video-player>"""))
        for(candidate in listOf("https://mp4upload.com.evil.invalid/video.mp4", "http://a2.mp4upload.com/video.mp4",
            "https://user:secret@a2.mp4upload.com/video.mp4", "https://a2.mp4upload.com:8080/video.mp4",
            "https://a2.mp4upload.com/image.jpg", "blob:temporary", "/relative.mp4")) {
            assertNull(candidate, Mp4UploadResolver.parse("""<video-player id="m4p"><video src="$candidate"></video></video-player>"""))
        }
        assertNull(Mp4UploadResolver.parse("""<video src="$url"></video>"""))
        assertNull(Mp4UploadResolver.parse("""<video-player id="m4p"><video src="https://evil.invalid/video.mp4"></video></video-player>
            <video src="$url"></video><script>player.src({src:"$url"})</script>"""))
    }
    @Test fun readsPublishedVideoConfigurationIncludingProviderPort() {
        val url = "https://a4.mp4upload.com:183/d/example/video.mp4"
        assertEquals(url, Mp4UploadResolver.parse("""player.src({type:"video/mp4",src:"$url"});"""))
        assertTrue(Mp4UploadResolver.supports("https://www.mp4upload.com/embed-example123.html"))
    }
    @Test fun rejectsOtherHostsCredentialsAndNonVideoLinks() {
        for(url in listOf("http://a4.mp4upload.com/video.mp4", "https://mp4upload.com.evil.invalid/video.mp4",
            "https://user:secret@a4.mp4upload.com/video.mp4", "https://a4.mp4upload.com/image.jpg")) {
            assertNull(Mp4UploadResolver.parse("""player.src({src:"$url"});"""))
        }
        assertNull(Mp4UploadResolver.parse("<video></video>"))
        assertFalse(Mp4UploadResolver.supports("https://www.mp4upload.com.evil.invalid/embed-example.html"))
    }
}
