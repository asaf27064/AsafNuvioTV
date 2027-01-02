package com.nuvio.tv.updater

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.asafnuvio.TestVersion
import com.nuvio.tv.data.remote.api.GitHubReleaseApi
import com.nuvio.tv.data.remote.dto.GitHubAssetDto
import com.nuvio.tv.data.remote.dto.GitHubReleaseDto
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class TestVersionUpdateTest {
    private val api = mockk<GitHubReleaseApi>()
    private val site = mockk<TestVersion>()
    private val installed = BuildConfig.VERSION_CODE.toLong()
    private val abis = listOf("arm64-v8a")
    private fun offer(code: Long) =
        TestVersion.Offer("1.2.0-an.999", code, "test.apk", "https://asafnuvio.asaf27064.workers.dev/tvapp/123456", 42, "Notes")
    private fun published(code: Long) {
        coEvery { api.getReleases(any(), any(), any(), any()) } returns Response.success(listOf(GitHubReleaseDto(
            tagName = BuildConfig.VERSION_NAME, body = "<!-- nuvio-fork-version-code: $code -->",
            assets = listOf(GitHubAssetDto("app-full-arm64-v8a-release.apk",
                "https://github.com/asaf27064/AsafNuvioTV/releases/download/test/app-full-arm64-v8a-release.apk", 42))
        )))
    }

    @Test fun `without a test version the public update and its errors stay as they are`() = runTest {
        coEvery { site.offer(any()) } returns null
        published(installed + 1)
        assertEquals(UpdateRepository(api).getLatestUpdate(abis), UpdateRepository(api, site).getLatestUpdate(abis))
        published(installed)
        assertTrue(UpdateRepository(api, site).getLatestUpdate(abis).exceptionOrNull() is NoEligibleUpdateException)
        coEvery { api.getReleases(any(), any(), any(), any()) } throws java.io.IOException("offline")
        assertTrue(UpdateRepository(api, site).getLatestUpdate(abis).exceptionOrNull() is java.io.IOException)
    }

    @Test fun `a test version is offered when it is the newest`() = runTest {
        coEvery { site.offer(any()) } returns offer(installed + 2)
        published(installed + 1)
        val update = UpdateRepository(api, site).getLatestUpdate(abis).getOrThrow()
        assertEquals(installed + 2, update.versionCode)
        assertEquals("https://asafnuvio.asaf27064.workers.dev/tvapp/123456", update.assetUrl)
        published(installed)
        assertEquals(installed + 2, UpdateRepository(api, site).getLatestUpdate(abis).getOrThrow().versionCode)
    }

    @Test fun `a newer public version wins over the test version`() = runTest {
        coEvery { site.offer(any()) } returns offer(installed + 2)
        published(installed + 3)
        assertEquals(installed + 3, UpdateRepository(api, site).getLatestUpdate(abis).getOrThrow().versionCode)
    }
}
