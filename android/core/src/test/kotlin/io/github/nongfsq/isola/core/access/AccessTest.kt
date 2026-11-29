package io.github.nongfsq.isola.core.access

import io.github.nongfsq.isola.core.engine.EngineReply
import io.github.nongfsq.isola.core.engine.EngineSnapshot
import io.github.nongfsq.isola.core.engine.MediaStoreInfo
import io.github.nongfsq.isola.core.engine.MediaStoreState
import io.github.nongfsq.isola.core.rules.MountDirs
import io.github.nongfsq.isola.core.rules.RuleFile
import io.github.nongfsq.isola.core.rules.Template
import io.github.nongfsq.isola.core.sirm.BackendKind
import io.github.nongfsq.isola.core.sirm.SirmReply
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

    @Test
    fun `the mediastore record is typed as CONTROL-API 3a writes it, and notes say why the filter waits`() {
        fun media(line: String) =
            EngineSnapshot
                .from(
                    EngineReply.parse(0, "isolad api=1 version=0.2.0\nengine state=running\n$line\nend\n", "")
                        as EngineReply.Ok,
                ).mediastore
        val on = media("mediastore state=on reason=- switch=1 apps=2 pid=1614 since=1795978084 deaths=0 errors=0")
        assertEquals(
            MediaStoreInfo(MediaStoreState.ON, null, true, 2, 1614, 1795978084, 0, 0),
            on,
        )
        val pending = media("mediastore state=off reason=pending switch=1 apps=2 pid=- since=- deaths=0 errors=0")
        assertEquals(MediaStoreInfo(MediaStoreState.OFF, "pending", true, 2, null, null, 0, 0), pending)
        assertEquals(FilterNote.NONE, SystemProviders.note(on, ProviderMode.ISOLATED))
        assertEquals(FilterNote.NEXT_START, SystemProviders.note(pending, ProviderMode.ISOLATED))
        // Default follows the global switch; Shared never asks for the filter.
        assertEquals(FilterNote.NEXT_START, SystemProviders.note(pending, ProviderMode.DEFAULT))
        assertEquals(FilterNote.NONE, SystemProviders.note(pending, ProviderMode.SHARED))
        val switchOff = media("mediastore state=off reason=not-enabled switch=0 apps=0 pid=- since=- deaths=0 errors=0")
        assertEquals(FilterNote.NONE, SystemProviders.note(switchOff, ProviderMode.DEFAULT))
        assertEquals(FilterNote.NEXT_START, SystemProviders.note(switchOff, ProviderMode.ISOLATED))
        val notes =
            mapOf(
                "off reason=install-failed" to FilterNote.FAILED,
                "disabled reason=kill-switch" to FilterNote.KILL_SWITCH,
                "disabled reason=crash-loop" to FilterNote.CRASH_LOOP,
                "disabled reason=denylist" to FilterNote.DENYLIST,
                "disabled reason=something-new" to FilterNote.UNKNOWN,
                "sleeping reason=-" to FilterNote.UNKNOWN,
            )
        for ((record, note) in notes) {
            assertEquals(
                note,
                SystemProviders.note(media("mediastore state=$record switch=1"), ProviderMode.ISOLATED),
                record,
            )
        }
        // Engines before P7 send no record.
        assertEquals(null, media("host root=magisk zygisk=magisk denylist=off"))
        assertEquals(FilterNote.NONE, SystemProviders.note(null, ProviderMode.ISOLATED))
    }

    @Test
    fun `the mount count reads both backends' MOUNT lines as 2_1 does`() {
        fun count(
            text: String,
            exit: Int = 0,
        ) = MountCount.of(SirmReply.parse(exit, text))
        val engine =
            "BACKEND=engine\nMOUNT=com.example.chat 4242 Android/data/com.example.chat/sdcard isolated\n" +
                "MOUNT=com.example.chat 4243 / normal\n"
        assertEquals(MountCount(2, 1), count(engine))
        val legacy =
            "MOUNT=com.example.chat 77 /data/media/0/Android/data/com.example.chat/sdcard\n" +
                "MOUNT=com.example.chat 78 -\n"
        assertEquals(MountCount(2, 1), count(legacy))
        assertEquals(MountCount(0, 0), count("SKIP=bad;name\n"))
        assertEquals(null, count("ERROR=isolad not responding\n", exit = 1))
    }
}
