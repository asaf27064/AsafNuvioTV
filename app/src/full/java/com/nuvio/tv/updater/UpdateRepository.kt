package com.nuvio.tv.updater

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.data.remote.api.GitHubReleaseApi
import com.nuvio.tv.updater.model.AppUpdate
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

internal class NoEligibleUpdateException : IllegalStateException("No compatible fork update found")

@Singleton
class UpdateRepository @Inject constructor(
    private val gitHubReleaseApi: GitHubReleaseApi,
    private val testVersion: com.nuvio.tv.asafnuvio.TestVersion? = null
) {
    // After the repository rename GitHub serves release files under the new name; the old name still redirects.
    private val downloadPrefixes = listOf(BuildConfig.GITHUB_REPO, BuildConfig.GITHUB_REPO_NEW_NAME).map {
        "https://github.com/${BuildConfig.GITHUB_OWNER}/$it/releases/download/"
    }

    /** AsafNuvio: the public update, or a newer test version for the owner's account (see [com.nuvio.tv.asafnuvio.TestVersion]). */
    suspend fun getLatestUpdate(supportedAbis: List<String>): Result<AppUpdate> {
        val regular = getPublicUpdate(supportedAbis)
        val test = testVersion?.offer(supportedAbis) ?: return regular
        if (test.code <= (regular.getOrNull()?.versionCode ?: 0L)) return regular
        return Result.success(AppUpdate(
            tag = test.tag, title = test.tag, notes = AsafNuvioNotes.asMarkdownList(test.notes), releaseUrl = null,
            assetName = test.fileName, assetUrl = test.url, assetSizeBytes = test.size, versionCode = test.code
        ))
    }

    private suspend fun getPublicUpdate(supportedAbis: List<String>): Result<AppUpdate> = try {
        // List releases includes prereleases; /latest does not. Inspect all pages.
        val releases = mutableListOf<com.nuvio.tv.data.remote.dto.GitHubReleaseDto>()
        var page = 1
        do {
            val response = gitHubReleaseApi.getReleases(
                owner = BuildConfig.GITHUB_OWNER, repo = BuildConfig.GITHUB_REPO, page = page++
            )
            check(response.isSuccessful) { "GitHub API error: ${response.code()}" }
            val batch = response.body() ?: error("Empty GitHub release response")
            releases.addAll(batch)
        } while (response.headers()["Link"].orEmpty().contains("rel=\"next\""))
        val selected = ReleaseSelector.eligibleReleases(releases)
            .filter { VersionUtils.isRemoteNewer(it.tagName, BuildConfig.VERSION_NAME,
                ReleaseSelector.versionCode(it), BuildConfig.VERSION_CODE.toLong()) }
            .firstNotNullOfOrNull { release ->
                AbiSelector.chooseBestApkAsset(release.assets, supportedAbis)?.takeIf { asset ->
                    downloadPrefixes.any(asset.browserDownloadUrl::startsWith) && (asset.size == null || asset.size > 0)
                }?.let { release to it }
            } ?: throw NoEligibleUpdateException()
        val (dto, asset) = selected
        Result.success(AppUpdate(
            tag = dto.tagName!!, title = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName,
            notes = AsafNuvioNotes.asMarkdownList(
                dto.body.orEmpty().replace(Regex("""<!-- nuvio-fork-version-code: [0-9]+ -->"""), "").trim()
            ),
            releaseUrl = dto.htmlUrl, assetName = asset.name, assetUrl = asset.browserDownloadUrl,
            assetSizeBytes = asset.size, versionCode = ReleaseSelector.versionCode(dto)
        ))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Result.failure(error)
    }
}

/**
 * AsafNuvio (Asaf, 2026-12-13): the notes are drawn as Markdown, where lines with a single line break between them
 * run together into one paragraph, so a list of "•" lines showed as one long run. Lines starting with "•", "-" or "*"
 * become Markdown list items, and other lines get a blank line around them, so every line stands on its own.
 */
internal object AsafNuvioNotes {
    private val bullet = Regex("""^[•·*-]\s+(.*)$""")

    fun asMarkdownList(notes: String): String {
        val out = mutableListOf<String>()
        var previous: Boolean? = null // true = list item, false = text, null = blank or start
        var inFence = false
        for (raw in notes.replace("\r", "").split('\n')) {
            val line = raw.trim()
            if (line.startsWith("```")) inFence = !inFence
            if (inFence || line.startsWith("```")) { out += raw; previous = null; continue }
            if (line.isEmpty()) { out += ""; previous = null; continue }
            val item = bullet.find(line)?.groupValues?.get(1)
            if (item != null) {
                if (previous == false) out += ""
                out += "- $item"
                previous = true
            } else {
                if (previous != null) out += ""
                out += line
                previous = false
            }
        }
        return out.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }
}
