package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.rules.Template
import io.github.nongfsq.isola.core.sirm.BackendKind
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** S2–S4's reads and edits beyond RuleFile: providers [F1], private roots, preview [B7], path edits [B2]. */
class AccessTest {
    private val photos = Template("BUILT_IN_PHOTOS", listOf("DCIM", "Pictures"), "")
    private val shots = Template("user-shots", listOf("Pictures/Screenshots"), "Shots")
    private val templates = listOf(photos, shots)

    private fun file(text: String) = RuleFile.parse(text.toByteArray())

    private val base =
        """{"packages":[{"package_name":"com.example.chat","user_id":0,"enabled":true,"mount_dirs":{"flags":0}}],""" +
            """"mount_dirs_templates":[]"""

    @Test
    fun `providers read and written as 2_1 means them, byte for byte where nothing changes`() {
        val none = file("$base}")
        assertEquals(ProviderMode.DEFAULT, AccessFile.providers(none, "com.example.chat"))
        // Default on a file without an override creates nothing.
        assertTrue(AccessFile.withProviders(none, "com.example.chat", ProviderMode.DEFAULT) === none)
        val isolated = AccessFile.withProviders(none, "com.example.chat", ProviderMode.ISOLATED)
        assertEquals(
            "$base,\"enhanced_mode\":{\"package_override\":[{\"name\":\"com.example.chat\"," +
                "\"app_interaction_fix\":true,\"user_id\":0}]}}",
            isolated.toBytes().decodeToString(),
        )
        assertEquals(ProviderMode.ISOLATED, AccessFile.providers(isolated, "com.example.chat"))
        val shared = AccessFile.withProviders(isolated, "com.example.chat", ProviderMode.SHARED)
        assertEquals(ProviderMode.SHARED, AccessFile.providers(shared, "com.example.chat"))
        assertContentEquals(
            "$base,\"enhanced_mode\":{\"package_override\":[]}}".toByteArray(),
            AccessFile.withProviders(shared, "com.example.chat", ProviderMode.DEFAULT).toBytes(),
        )
    }

    @Test
    fun `an existing override is edited in place, keeping its keys, and repeats go`() {
        val text =
            "$base,\"enhanced_mode\":{\"rename_fix\":true,\"package_override\":[" +
                "{\"name\":\"com.example.chat\",\"app_interaction_fix\":false,\"user_id\":0,\"note\":1}," +
                "{\"name\":\"com.example.other\",\"app_interaction_fix\":true,\"user_id\":0}," +
                "{\"name\":\"com.example.chat\",\"app_interaction_fix\":false}]}}"
        val edited = AccessFile.withProviders(file(text), "com.example.chat", ProviderMode.ISOLATED)
        assertEquals(
            "$base,\"enhanced_mode\":{\"rename_fix\":true,\"package_override\":[" +
                "{\"name\":\"com.example.chat\",\"app_interaction_fix\":true,\"user_id\":0,\"note\":1}," +
                "{\"name\":\"com.example.other\",\"app_interaction_fix\":true,\"user_id\":0}]}}",
            edited.toBytes().decodeToString(),
        )
        // Another user's override is not this app's.
        val user10 = "$base,\"enhanced_mode\":{\"package_override\":[{\"name\":\"com.example.chat\",\"user_id\":10}]}}"
        assertEquals(ProviderMode.DEFAULT, AccessFile.providers(file(user10), "com.example.chat"))
    }

    @Test
    fun `private roots follow the rule, then the file, then 2_1's default`() {
        assertEquals(
            listOf("Android/data/com.example.chat/sdcard"),
            AccessFile.privateRoots(file("$base}"), "com.example.chat", listOf("com.example.chat")),
        )
        val global = file("$base,\"default_target\":\"Android/data/%s/cache/sdcard\"}")
        assertEquals(
            listOf("Android/data/a.b/cache/sdcard", "Android/data/a.c/cache/sdcard"),
            AccessFile.privateRoots(global, "shared-a", listOf("a.b", "a.c")),
        )
        val own =
            file(
                "{\"packages\":[{\"package_name\":\"x.y\",\"user_id\":0,\"redirect_target\":\"Isolated/%s\"}]," +
                    "\"mount_dirs_templates\":[],\"default_target\":\"Other/%s\"}",
            )
        assertEquals(listOf("Isolated/x.y"), AccessFile.privateRoots(own, "x.y", listOf("x.y")))
    }

    @Test
    fun `exports are read as paths for the app's user 0 only`() {
        val text =
            "$base,\"observers\":[{\"package_name\":\"com.example.chat\",\"source\":\"A\",\"target\":\"B\"," +
                "\"enabled\":true},{\"package_name\":\"com.example.chat\",\"user_id\":10,\"source\":\"C\"," +
                "\"target\":\"D\",\"enabled\":true},{\"package_name\":\"com.example.chat\",\"user_id\":0," +
                "\"source\":\"E\",\"target\":\"F\",\"enabled\":false}]}"
        assertEquals(
            listOf(ExportPaths("A", "B", true), ExportPaths("E", "F", false)),
            AccessFile.exports(file(text), "com.example.chat"),
        )
    }

    @Test
    fun `the preview tags real, mixed and private folders, and lists what is hidden`() {
        val m = MountDirs(listOf("user-shots"), listOf("Music", "Movies/Kids"))
        val preview =
            FolderPreview.of(
                templates,
                m,
                realTop = listOf("Android", "DCIM", "Download", "Movies", "Music", "Pictures"),
                privateTop = listOf("Download", "Tencent", "Android", "music"),
            )
        assertEquals(
            listOf(
                PreviewEntry("Download", PreviewTag.PRIVATE),
                PreviewEntry("Movies", PreviewTag.MIXED, listOf("Kids")),
                PreviewEntry("Music", PreviewTag.REAL),
                PreviewEntry("Pictures", PreviewTag.MIXED, listOf("Screenshots")),
                PreviewEntry("Tencent", PreviewTag.PRIVATE),
            ),
            preview.entries,
        )
        assertEquals(listOf("DCIM", "Download"), preview.hidden)
        val all =
            FolderPreview.of(
                listOf(photos),
                MountDirs(listOf("BUILT_IN_PHOTOS")),
                listOf("DCIM", "Pictures"),
                emptyList(),
            )
        assertEquals(emptyList(), all.hidden)
    }

    @Test
    fun `adding, renaming and removing listed folders keep B4`() {
        val m = MountDirs(emptyList(), listOf("Books", "Movies/Kids", "Music"))
        assertEquals(
            PathEdit.Done(MountDirs(emptyList(), listOf("Books", "Music", "Movies")), "Movies", listOf("Movies/Kids")),
            FolderEdits.add(templates, m, "Movies"),
        )
        assertEquals(
            PathEdit.Done(MountDirs(emptyList(), listOf("Novels", "Movies/Kids", "Music")), "Novels", emptyList()),
            FolderEdits.rename(templates, m, "Books", "/sdcard/Novels/"),
        )
        val refused = FolderEdits.rename(templates, m, "Books", "Music") as PathEdit.Refused
        assertEquals(FolderConflict.Duplicate("Music", "Music"), refused.check.reason)
        assertEquals(MountDirs(emptyList(), listOf("Books", "Music")), FolderEdits.remove(m, "Movies/Kids"))
        assertTrue(FolderEdits.remove(m, "Nope") === m)
    }

    @Test
    fun `system providers apply on Storage Isolation, and on the engine only with its mediastore record`() {
        fun snapshot(extra: String) =
            EngineSnapshot.from(
                EngineReply.parse(0, "isolad api=1 version=0.3.0\nengine state=running\n${extra}end\n", "")
                    as EngineReply.Ok,
            )
        assertEquals(ProvidersSupport.STORAGE_ISOLATION, SystemProviders.support(BackendKind.STORAGE_ISOLATION, null))
        assertEquals(ProvidersSupport.STORAGE_ISOLATION, SystemProviders.support(null, null))
        assertEquals(ProvidersSupport.NOT_AVAILABLE, SystemProviders.support(BackendKind.ENGINE, null))
        assertEquals(ProvidersSupport.NOT_AVAILABLE, SystemProviders.support(BackendKind.ENGINE, snapshot("")))
        assertEquals(
            ProvidersSupport.ENGINE,
            SystemProviders.support(BackendKind.ENGINE, snapshot("mediastore state=on\n")),
        )
    }
}
