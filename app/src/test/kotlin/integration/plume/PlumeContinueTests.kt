package org.jellyfin.androidtv.integration.plume

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.util.UUID

class PlumeContinueTests : FunSpec({
	fun item(
		type: BaseItemKind = BaseItemKind.EPISODE,
		name: String = "Episode Name",
		seriesName: String? = "Series Name",
		parentIndexNumber: Int? = 2,
		indexNumber: Int? = 5,
		productionYear: Int? = null,
		premiereDate: LocalDateTime? = null,
		userData: UserItemDataDto? = null,
		runTimeTicks: Long? = null,
		imageTags: Map<ImageType, String>? = null,
		backdropImageTags: List<String>? = null,
		parentPrimaryImageItemId: String? = null,
		parentPrimaryImageTag: String? = null,
	) = BaseItemDto(
		id = UUID.randomUUID(),
		type = type,
		name = name,
		seriesName = seriesName,
		parentIndexNumber = parentIndexNumber,
		indexNumber = indexNumber,
		productionYear = productionYear,
		premiereDate = premiereDate,
		userData = userData,
		runTimeTicks = runTimeTicks,
		imageTags = imageTags,
		backdropImageTags = backdropImageTags,
		parentPrimaryImageItemId = parentPrimaryImageItemId,
		parentPrimaryImageTag = parentPrimaryImageTag,
	)

	fun userData(positionTicks: Long = 0L) = UserItemDataDto(
		playbackPositionTicks = positionTicks,
		playCount = 0,
		isFavorite = false,
		played = false,
		key = "test",
		itemId = UUID.randomUUID(),
	)

	// Title / subtitle mapping

	test("episode title is the series name, subtitle carries season, episode and episode name") {
		val entry = PlumeContinueMapper.toEntry(item(), null)!!
		entry.title shouldBe "Series Name"
		entry.subtitle shouldBe "S2 · E5 — Episode Name"
	}

	test("episode without series name falls back to the item name as title") {
		PlumeContinueMapper.title(item(seriesName = null)) shouldBe "Episode Name"
		PlumeContinueMapper.title(item(seriesName = "  ")) shouldBe "Episode Name"
	}

	test("episode subtitle omits null season/episode parts") {
		PlumeContinueMapper.subtitle(item(parentIndexNumber = null)) shouldBe "E5 — Episode Name"
		PlumeContinueMapper.subtitle(item(indexNumber = null)) shouldBe "S2 — Episode Name"
		PlumeContinueMapper.subtitle(item(parentIndexNumber = null, indexNumber = null)) shouldBe "Episode Name"
	}

	test("movie title is its name and subtitle is the production year") {
		val entry = PlumeContinueMapper.toEntry(
			item(type = BaseItemKind.MOVIE, name = "A Movie", productionYear = 1999),
			null,
		)!!
		entry.title shouldBe "A Movie"
		entry.subtitle shouldBe "1999"
	}

	test("movie subtitle falls back to premiere year and then to empty") {
		val premiere = LocalDateTime.of(2001, 3, 4, 0, 0)
		PlumeContinueMapper.subtitle(item(type = BaseItemKind.MOVIE, premiereDate = premiere)) shouldBe "2001"
		PlumeContinueMapper.subtitle(item(type = BaseItemKind.MOVIE)) shouldBe ""
	}

	// Progress mapping

	test("progress is position over runtime") {
		PlumeContinueMapper.progress(item(userData = userData(500L), runTimeTicks = 1000L)) shouldBe 0.5f
	}

	test("progress is zero for next-up and missing data") {
		PlumeContinueMapper.progress(item()) shouldBe 0f
		PlumeContinueMapper.progress(item(runTimeTicks = 1000L)) shouldBe 0f
		PlumeContinueMapper.progress(item(userData = userData(10L))) shouldBe 0f
		PlumeContinueMapper.progress(item(userData = userData(10L), runTimeTicks = 0L)) shouldBe 0f
		PlumeContinueMapper.progress(item(userData = userData(0L), runTimeTicks = 1000L)) shouldBe 0f
	}

	test("progress is clamped to 1 when position exceeds runtime") {
		PlumeContinueMapper.progress(item(userData = userData(2000L), runTimeTicks = 1000L)) shouldBe 1f
	}

	// Image selection

	test("own primary image wins over parent primary and backdrop") {
		val picked = PlumeContinueMapper.pickImage(
			item(
				imageTags = mapOf(ImageType.PRIMARY to "own-tag"),
				backdropImageTags = listOf("backdrop-tag"),
				parentPrimaryImageItemId = UUID.randomUUID().toString(),
				parentPrimaryImageTag = "parent-tag",
			)
		)!!
		picked.tag shouldBe "own-tag"
		picked.type shouldBe ImageType.PRIMARY
	}

	test("parent primary is used when the item has no primary, backdrop after that") {
		val parentId = UUID.randomUUID()
		val fromParent = PlumeContinueMapper.pickImage(
			item(
				backdropImageTags = listOf("backdrop-tag"),
				parentPrimaryImageItemId = parentId.toString(),
				parentPrimaryImageTag = "parent-tag",
			)
		)!!
		fromParent.tag shouldBe "parent-tag"
		fromParent.item shouldBe parentId

		val fromBackdrop = PlumeContinueMapper.pickImage(item(backdropImageTags = listOf("backdrop-tag")))!!
		fromBackdrop.tag shouldBe "backdrop-tag"
		fromBackdrop.type shouldBe ImageType.BACKDROP
	}

	test("movie backdrop wins over the portrait poster, poster is the fallback") {
		val fromBackdrop = PlumeContinueMapper.pickImage(
			item(
				type = BaseItemKind.MOVIE,
				imageTags = mapOf(ImageType.PRIMARY to "poster-tag"),
				backdropImageTags = listOf("backdrop-tag"),
			)
		)!!
		fromBackdrop.tag shouldBe "backdrop-tag"
		fromBackdrop.type shouldBe ImageType.BACKDROP

		val posterOnly = PlumeContinueMapper.pickImage(
			item(type = BaseItemKind.MOVIE, imageTags = mapOf(ImageType.PRIMARY to "poster-tag"))
		)!!
		posterOnly.tag shouldBe "poster-tag"
		posterOnly.type shouldBe ImageType.PRIMARY
	}

	test("series backdrop wins over the portrait poster") {
		val picked = PlumeContinueMapper.pickImage(
			item(
				type = BaseItemKind.SERIES,
				imageTags = mapOf(ImageType.PRIMARY to "poster-tag"),
				backdropImageTags = listOf("backdrop-tag"),
			)
		)!!
		picked.type shouldBe ImageType.BACKDROP
	}

	test("no image anywhere picks nothing") {
		PlumeContinueMapper.pickImage(item()) shouldBe null
		PlumeContinueMapper.toEntry(item(), null)?.artworkToken shouldBe null
	}

	// Token sanitation

	test("artwork tokens are deterministic, opaque and match Plume's regex") {
		val token = plumeArtworkToken("item-1", "http://server:8096/Items/x/Images/Primary?t=secret")
		token shouldBe plumeArtworkToken("item-1", "http://server:8096/Items/x/Images/Primary?t=secret")
		(PlumeContract.TOKEN_REGEX.matches(token)) shouldBe true
		(token.contains("secret")) shouldBe false
		(token.contains("server")) shouldBe false
		plumeArtworkToken("item-1", "http://other") shouldNotBe token
	}

	test("token validation rejects traversal and separators") {
		PlumeContract.isValidToken("abcDEF-123_xyz") shouldBe true
		PlumeContract.isValidToken("../secret") shouldBe false
		PlumeContract.isValidToken("..\\secret") shouldBe false
		PlumeContract.isValidToken("a/b") shouldBe false
		PlumeContract.isValidToken("") shouldBe false
	}

	// Entry / row building

	test("blank titles and invalid ids never reach a row") {
		PlumeContinueMapper.toEntry(item(name = "", seriesName = null), null) shouldBe null
		val rows = PlumeContinueMapper.buildRows(
			listOf(
				PlumeCacheEntry(id = "bad/id", title = "Bad"),
				PlumeCacheEntry(id = UUID.randomUUID().toString(), title = " "),
				PlumeCacheEntry(id = UUID.randomUUID().toString(), title = "Good"),
			)
		) { true }
		rows.size shouldBe 1
		rows.single()[PlumeContract.COL_TITLE] shouldBe "Good"
	}

	test("rows expose exact contract values and never the private source URL") {
		val sourceUrl = "http://server:8096/Items/x/Images/Primary?api_key=secret"
		val entry = PlumeContinueMapper.toEntry(item(userData = userData(250L), runTimeTicks = 1000L), sourceUrl)!!
		val withoutArtwork = PlumeContinueMapper.buildRows(listOf(entry)) { false }.single()
		withoutArtwork[PlumeContract.COL_ARTWORK_URI] shouldBe null

		val row = PlumeContinueMapper.buildRows(listOf(entry)) { true }.single()
		row[PlumeContract.COL_ID] shouldBe entry.id
		row[PlumeContract.COL_PROGRESS] shouldBe "0.25"
		row[PlumeContract.COL_PLAY_URI] shouldBe "plume-jellyfin://play/${entry.id}"
		row[PlumeContract.COL_ARTWORK_URI] shouldBe "content://dev.plume.jellyfin/artwork/${entry.artworkToken}"
		(PlumeContract.ARTWORK_REGEX.matches(row[PlumeContract.COL_ARTWORK_URI]!!)) shouldBe true
		row.values.none { it?.contains("secret") == true || it?.contains("server") == true } shouldBe true
	}

	test("row progress is clamped and rendered as a string fraction") {
		val entry = PlumeCacheEntry(id = UUID.randomUUID().toString(), title = "T", progress = 1.7f)
		PlumeContinueMapper.buildRows(listOf(entry)) { false }
			.single()[PlumeContract.COL_PROGRESS] shouldBe "1.0"
	}

	test("contract constants match the fixed Plume contract") {
		PlumeContract.AUTHORITY shouldBe "dev.plume.jellyfin"
		// CONTINUE_WATCHING_URI itself is android.net.Uri (a stub in local unit
		// tests); its literal value is composed from these verified parts.
		"content://${PlumeContract.AUTHORITY}/${PlumeContract.PATH_CONTINUE_WATCHING}" shouldBe
			"content://dev.plume.jellyfin/v1/continue_watching"
		"content://${PlumeContract.AUTHORITY}/${PlumeContract.PATH_WATCHLIST}" shouldBe
			"content://dev.plume.jellyfin/v1/watchlist"
		PlumeContract.COLUMNS shouldBe listOf("id", "title", "subtitle", "progress", "artwork_uri", "play_uri")
	}

	// Watchlist (server favorites) mapping — same mapper as continue-watching

	test("favorited series maps to its name with production year subtitle and raw progress") {
		val entry = PlumeContinueMapper.toEntry(
			item(
				type = BaseItemKind.SERIES,
				name = "Saved Series",
				seriesName = null,
				productionYear = 2015,
				userData = userData(250L),
				runTimeTicks = 1000L,
			),
			null,
		)!!
		entry.title shouldBe "Saved Series"
		entry.subtitle shouldBe "2015"
		entry.progress shouldBe 0.25f
	}

	test("favorited episode and movie map exactly like continue-watching entries") {
		val episode = PlumeContinueMapper.toEntry(item(), null)!!
		episode.title shouldBe "Series Name"
		episode.subtitle shouldBe "S2 · E5 — Episode Name"

		val movie = PlumeContinueMapper.toEntry(
			item(type = BaseItemKind.MOVIE, name = "Saved Movie", productionYear = 2020),
			null,
		)!!
		movie.title shouldBe "Saved Movie"
		movie.subtitle shouldBe "2020"
		movie.progress shouldBe 0f
	}

	test("watchlist dedup keeps the first occurrence per id in server order") {
		val first = item()
		val duplicate = first.copy(name = "Duplicate")
		val other = item()
		PlumeContinueMapper.dedupById(listOf(first, duplicate, other, first)) shouldBe listOf(first, other)
	}

	// Store round-trip

	test("store round-trips entries and session key through the JSON file") {
		val dir = Files.createTempDirectory("plume-store-test").toFile()
		try {
			val store = PlumeContinueStore(dir)
			val entries = listOf(
				PlumeCacheEntry(
					id = UUID.randomUUID().toString(),
					title = "Series",
					subtitle = "S1 · E1 — Pilot",
					progress = 0.5f,
					artworkToken = "abc123",
					artworkSourceUrl = "http://private/primary",
				),
				PlumeCacheEntry(id = UUID.randomUUID().toString(), title = "Movie", progress = 0f),
			)
			store.save("server-1:user-1", entries)
			val loaded = PlumeContinueStore(dir).load()
			loaded.sessionKey shouldBe "server-1:user-1"
			loaded.entries shouldBe entries
		} finally {
			dir.deleteRecursively()
		}
	}

	test("store serves artwork only for valid known tokens and clears everything") {
		val dir = Files.createTempDirectory("plume-store-test").toFile()
		try {
			val store = PlumeContinueStore(dir)
			store.save(
				"server-1:user-1",
				listOf(PlumeCacheEntry(id = "id-1", title = "T", artworkToken = "token-1")),
			)
			val file = store.artworkFileForWrite("token-1")
			file.writeBytes(byteArrayOf(1, 2, 3))
			store.artworkFile("token-1")?.readBytes()?.toList() shouldBe listOf<Byte>(1, 2, 3)
			store.artworkFile("../continue_watching") shouldBe null
			store.artworkFile("unknown-token") shouldBe null

			// Saving a new feed prunes artwork that is no longer referenced.
			store.save("server-1:user-1", listOf(PlumeCacheEntry(id = "id-2", title = "T2")))
			store.artworkFile("token-1") shouldBe null

			store.clear()
			store.load() shouldBe PlumeCacheFile()
			store.artworkDir.listFiles().orEmpty().size shouldBe 0
		} finally {
			dir.deleteRecursively()
		}
	}

	test("store keeps continue-watching and watchlist distinct under one session key") {
		val dir = Files.createTempDirectory("plume-store-test").toFile()
		try {
			val store = PlumeContinueStore(dir)
			// Same item (and same shared artwork token) may appear in both lists.
			val shared = PlumeCacheEntry(id = "shared-id", title = "Shared", artworkToken = "shared-token")
			val continueOnly = PlumeCacheEntry(id = "cw-id", title = "Resuming")
			val watchlistOnly = PlumeCacheEntry(id = "wl-id", title = "Saved", artworkToken = "wl-token")
			store.save("server-1:user-1", listOf(shared, continueOnly), listOf(shared, watchlistOnly))

			val loaded = PlumeContinueStore(dir).load()
			loaded.sessionKey shouldBe "server-1:user-1"
			loaded.entries shouldBe listOf(shared, continueOnly)
			loaded.watchlist shouldBe listOf(shared, watchlistOnly)
			loaded.hasArtworkToken("shared-token") shouldBe true
			loaded.hasArtworkToken("wl-token") shouldBe true

			// Artwork referenced by either list survives pruning on the next save.
			store.artworkFileForWrite("shared-token").writeBytes(byteArrayOf(7))
			store.artworkFileForWrite("wl-token").writeBytes(byteArrayOf(8))
			store.save("server-1:user-1", listOf(shared), listOf(watchlistOnly))
			store.artworkFile("shared-token") shouldNotBe null
			store.artworkFile("wl-token") shouldNotBe null

			// Clearing empties both lists and all artwork at once.
			store.clear()
			store.load() shouldBe PlumeCacheFile()
			store.artworkDir.listFiles().orEmpty().size shouldBe 0
		} finally {
			dir.deleteRecursively()
		}
	}
})
