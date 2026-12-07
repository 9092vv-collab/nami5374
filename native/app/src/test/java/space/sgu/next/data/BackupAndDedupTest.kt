package space.sgu.next.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import space.sgu.next.core.storage.JsonCodec
import space.sgu.next.core.storage.SecretVault
import space.sgu.next.core.storage.obj
import space.sgu.next.data.backup.BackupRepository
import space.sgu.next.data.character.CharacterRepository
import space.sgu.next.data.drive.GoogleDriveService
import space.sgu.next.data.reference.ReferenceRepository
import space.sgu.next.data.settings.SettingsRepository
import java.io.File

class BackupAndDedupTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun referenceRepositoryHidesSessionAttachmentsAndDeduplicatesCleanly() = runTest {
        val refsDir = tempFolder.newFolder("references")
        File(refsDir, "folders.json").writeText(
            """[{"id":"f1","name":"베이직"},{"id":"f2","name":"베이직"},{"id":"f3","name":"페르소나"}]""",
        )
        File(refsDir, "index.json").writeText(
            """[
                {"id":"r1","name":"가이드","kind":"text","mode":"always","folderId":"f1","ext":"md","createdAt":100},
                {"id":"r2","name":"가이드","kind":"text","mode":"always","folderId":"f2","ext":"md","createdAt":200},
                {"id":"r3","name":"세션첨부","kind":"text","mode":"always","folderId":null,"sessionOf":"c1","ext":"txt","createdAt":300}
            ]""",
        )
        File(refsDir, "r1.md").writeText("old")
        File(refsDir, "r2.md").writeText("new")

        val repo = ReferenceRepository(refsDir)
        repo.refresh()
        // sessionOf item must be hidden from visible list
        assertEquals(2, repo.state.value.items.size)
        assertTrue(repo.state.value.duplicates.hasDuplicates)
        assertEquals(1, repo.state.value.duplicates.duplicateFolderCount)
        assertEquals(1, repo.state.value.duplicates.duplicateItemCount)

        val removed = repo.deduplicate()
        assertEquals(1, removed.duplicateFolderCount)
        assertEquals(1, removed.duplicateItemCount)

        assertEquals(2, repo.state.value.folders.size)
        assertEquals(1, repo.state.value.items.size)
        assertEquals("f1", repo.state.value.items[0].folderId)
        assertEquals("r2", repo.state.value.items[0].id)
        assertFalse(repo.state.value.duplicates.hasDuplicates)

        // Session attachment must still be preserved in index.json
        val rawIndex = JsonCodec.parseArrayOrNull(File(refsDir, "index.json").readText())
        assertEquals(2, rawIndex?.size)
    }

    @Test
    fun backupExportExcludesImagesAndImportMergesReferencesWithoutDuplicates() = runTest {
        val srcFiles = tempFolder.newFolder("src_files")
        val srcChars = File(srcFiles, "characters/c1").apply { mkdirs() }
        File(srcChars, "card.json").writeText("""{"data":{"name":"나미","creator":"작가"}}""")
        File(srcChars, "meta.json").writeText("""{"updated":1234,"sum":1,"name":"나미","creator":"작가"}""")
        File(srcChars, "workshop.json").writeText("""{"turns":[]}""")
        File(srcChars, "imagegen.json").writeText("""{"presets":[]}""")
        File(srcChars, "icon.png").writeBytes(byteArrayOf(9, 8, 7))

        val srcRefs = File(srcFiles, "references").apply { mkdirs() }
        File(srcRefs, "folders.json").writeText("""[{"id":"fld_src","name":"베이직"}]""")
        File(srcRefs, "index.json").writeText(
            """[
                {"id":"ref_src","name":"가이드","kind":"text","mode":"always","folderId":"fld_src","ext":"md","createdAt":100},
                {"id":"ref_img","name":"사진","kind":"image","mode":"off","folderId":"fld_src","ext":"png","createdAt":101}
            ]""",
        )
        File(srcRefs, "ref_src.md").writeText("본문 내용")
        File(srcRefs, "ref_img.png").writeBytes(byteArrayOf(1, 2, 3))

        val srcSettingsDir = File(srcFiles, "settings").apply { mkdirs() }
        File(srcSettingsDir, "templates.json").writeText("""[{"id":"t1","name":"기본"}]""")
        File(srcSettingsDir, "art-styles.json").writeText("""[{"id":"s1","name":"수채화"}]""")
        File(srcFiles, "settings.json").writeText("""{"providers":[{"id":"p1","name":"OpenAI"}],"models":[{"id":"m1"}],"customKeep":"ok"}""")

        val srcCharRepo = CharacterRepository(File(srcFiles, "characters"))
        val srcRefRepo = ReferenceRepository(File(srcFiles, "references"))
        val srcSetRepo = SettingsRepository(File(srcFiles, "settings.json"))
        val srcVault = SecretVault(File(srcFiles, "secrets.json"))
        val srcBackup = BackupRepository(srcFiles, srcCharRepo, srcRefRepo, srcSetRepo, srcVault)

        val exported = srcBackup.exportJson(includeSecrets = false)
        val preview = srcBackup.inspectBackup(exported)
        assertEquals(1, preview.characters)
        assertEquals(1, preview.references) // image reference excluded!
        assertEquals(1, preview.providers)
        assertEquals(1, preview.models)
        assertEquals(1, preview.templates)
        assertEquals(1, preview.styles)

        val parsed = JsonCodec.parseObjectOrNull(exported)
        assertNotNull(parsed?.obj("_characters")?.obj("items")?.obj("c1")?.obj("workshop"))

        // Import into a destination that ALREADY has the same folder & reference under DIFFERENT IDs
        val dstFiles = tempFolder.newFolder("dst_files")
        val dstRefs = File(dstFiles, "references").apply { mkdirs() }
        File(dstRefs, "folders.json").writeText("""[{"id":"fld_dst","name":"베이직"}]""")
        File(dstRefs, "index.json").writeText(
            """[{"id":"ref_dst","name":"가이드","kind":"text","mode":"always","folderId":"fld_dst","ext":"md","createdAt":50}]""",
        )
        File(dstRefs, "ref_dst.md").writeText("예전 내용")

        val dstCharRepo = CharacterRepository(File(dstFiles, "characters"))
        val dstRefRepo = ReferenceRepository(File(dstFiles, "references"))
        val dstSetRepo = SettingsRepository(File(dstFiles, "settings.json"))
        val dstVault = SecretVault(File(dstFiles, "secrets.json"))
        val dstBackup = BackupRepository(dstFiles, dstCharRepo, dstRefRepo, dstSetRepo, dstVault)

        val report = dstBackup.importJson(exported)
        assertEquals(1, report.characters)
        assertEquals(1, report.references)
        assertEquals(1, dstRefRepo.state.value.folders.size)
        assertEquals(1, dstRefRepo.state.value.items.size)
        assertFalse("Restoring backup must not create duplicate references", dstRefRepo.state.value.duplicates.hasDuplicates)
        assertEquals("본문 내용", File(dstRefs, "ref_dst.md").readText())
        assertTrue("Safety snapshot should exist", File(dstFiles, "backup-before-restore.json").isFile)
    }

    @Test
    fun googleDriveHelpersParseClientSecretAndPkce() {
        val verifier = GoogleDriveService.generateCodeVerifier()
        val challenge = GoogleDriveService.codeChallengeS256(verifier)
        assertTrue(verifier.length >= 43)
        assertTrue(challenge.length >= 43)

        val params = GoogleDriveService.parseQueryParams("code=abc%2F123&state=xyz")
        assertEquals("abc/123", params["code"])
        assertEquals("xyz", params["state"])

        val tmpDir = tempFolder.newFolder("gd")
        val vault = SecretVault(File(tmpDir, "secrets.json"))
        val backup = BackupRepository(
            tmpDir,
            CharacterRepository(File(tmpDir, "characters")),
            ReferenceRepository(File(tmpDir, "references")),
            SettingsRepository(File(tmpDir, "settings.json")),
            vault,
        )
        val drive = GoogleDriveService(vault, backup)
        val creds = drive.parseClientSecretJson(
            """{"installed":{"client_id":"123.apps.googleusercontent.com","client_secret":"sec-456"}}""",
        )
        assertEquals("123.apps.googleusercontent.com", creds.clientId)
        assertEquals("sec-456", creds.clientSecret)
    }
}
