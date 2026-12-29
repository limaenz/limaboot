package dev.lima.limaboot

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CancellationException

class UpdateTest {
    private val sample = Artifact("8.1.8", 3, "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
    private fun release(asset: Artifact = sample) = JSONObject()
        .put("tag_name", "v8.1.8").put("prerelease", false).put("draft", false)
        .put("assets", JSONArray().put(JSONObject().put("name", "nightjar-8.1.8.apk")
            .put("size", asset.size).put("digest", "sha256:${asset.digest}").put("browser_download_url", asset.url)))

    @Test fun requireExactOfficialUrlAndDigest() {
        assertEquals(sample, artifact(release()))
        val fake = release()
        fake.getJSONArray("assets").getJSONObject(0).put("browser_download_url", "https://example.com/same.apk")
        assertNull(artifact(fake))
        assertNull(artifact(release(sample.copy(digest = "abc"))))
        assertNull(artifact(release(sample.copy(size = -2))))
        assertNull(artifact(release(sample.copy(size = 300000000))))
        assertNull(artifact(release().put("prerelease", true)))
    }

    @Test fun verifyStreamAndRejectTruncationTamperingOrExcess() {
        val file = File.createTempFile("nightjar", ".part")
        try {
            copyVerified("abc".byteInputStream(), file, sample) {}
            assertEquals("abc", file.readText())
            for (text in listOf("ab", "abd", "abcd")) {
                assertThrows(IllegalStateException::class.java) {
                    copyVerified(text.byteInputStream(), file, sample) {}
                }
            }
            assertThrows(CancellationException::class.java) {
                copyVerified("abc".byteInputStream(), file, sample) { throw CancellationException() }
            }
        } finally {
            file.delete()
        }
    }
}
