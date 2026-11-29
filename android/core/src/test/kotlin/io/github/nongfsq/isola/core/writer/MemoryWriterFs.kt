package io.github.nongfsq.isola.core.writer

import java.io.IOException

/**
 * An in-memory [WriterFs] for the writer's JVM tests. It logs every call that changes
 * something or reaches the disk, so the tests can check the order of the steps, and it
 * can fail chosen calls.
 */
class MemoryWriterFs : WriterFs {
    class Node(
        val isDir: Boolean = false,
        var mode: Int = 0,
    ) {
        var bytes: ByteArray = ByteArray(0)
        var uid: Int = 0
        var gid: Int = 0
        var label: String? = null
        var accessNanos: Long = 0
        var modifyNanos: Long = 0

        /** New for every created file, so a rename shows as a new inode. */
        val inode: Long = nextInode++
    }

    val nodes = sortedMapOf<String, Node>()
    val log = mutableListOf<String>()

    /** Monotonic fake time for new or written files. */
    var now: Long = 1_700_000_000_000_000_000

    var failCreate: (String) -> Boolean = { false }
    var failWrite: (String) -> Boolean = { false }
    var failSync: (String) -> Boolean = { false }
    var failRename: (String) -> Boolean = { false }
    var failMkdir: (String) -> Boolean = { false }

    fun dir(path: String) {
        nodes[path] = Node(isDir = true, mode = 0b111_101_101)
    }

    fun file(
        path: String,
        bytes: ByteArray,
        label: String? = "u:object_r:adb_data_file:s0",
        modifyNanos: Long = now,
    ): Node =
        Node(mode = 0b110_000_000).also {
            it.bytes = bytes
            it.label = label
            it.accessNanos = modifyNanos
            it.modifyNanos = modifyNanos
            nodes[path] = it
        }

    fun children(dir: String): List<String> =
        nodes.keys.filter { it.startsWith("$dir/") && '/' !in it.substring(dir.length + 1) }

    private fun parentExists(path: String): Boolean = nodes[path.substringBeforeLast('/')]?.isDir == true

    private fun node(path: String): Node = nodes[path] ?: throw IOException("$path: ENOENT")

    override fun stat(path: String): FileStat? =
        nodes[path]?.let {
            FileStat(!it.isDir, it.isDir, it.uid, it.gid, it.mode, it.accessNanos, it.modifyNanos)
        }

    override fun readFile(path: String): ByteArray = node(path).bytes.copyOf()

    override fun mkdir(
        path: String,
        mode: Int,
    ) {
        log += "mkdir $path"
        if (failMkdir(path) || path in nodes || !parentExists(path)) throw IOException("mkdir $path")
        nodes[path] = Node(isDir = true, mode = mode)
    }

    override fun chmod(
        path: String,
        mode: Int,
    ) {
        node(path).mode = mode
    }

    override fun list(dir: String): List<String>? =
        if (nodes[dir]?.isDir == true) children(dir).map { it.substringAfterLast('/') } else null

    override fun label(path: String): String? = node(path).label

    override fun create(
        path: String,
        mode: Int,
    ): WriterFile {
        log += "create $path"
        if (failCreate(path) || !parentExists(path)) throw IOException("create $path")
        val n = nodes[path] ?: Node(mode = mode).also { nodes[path] = it }
        n.bytes = ByteArray(0)
        n.modifyNanos = ++now
        return File(path, n)
    }

    private inner class File(
        val path: String,
        val node: Node,
    ) : WriterFile {
        override fun write(bytes: ByteArray) {
            if (failWrite(path)) {
                node.bytes = bytes.copyOf(bytes.size / 2)
                throw IOException("write $path: short write")
            }
            node.bytes += bytes
            node.modifyNanos = ++now
        }

        override fun chown(
            uid: Int,
            gid: Int,
        ) {
            log += "chown $path $uid:$gid"
            node.uid = uid
            node.gid = gid
        }

        override fun chmod(mode: Int) {
            node.mode = mode
        }

        override fun setLabel(label: String) {
            log += "label $path $label"
            node.label = label
        }

        override fun setTimes(
            accessNanos: Long,
            modifyNanos: Long,
        ) {
            node.accessNanos = accessNanos
            node.modifyNanos = modifyNanos
        }

        override fun sync() {
            log += "fsync $path"
            if (failSync(path)) throw IOException("fsync $path")
        }

        override fun close() = Unit
    }

    override fun rename(
        from: String,
        to: String,
    ) {
        log += "rename $from $to"
        if (failRename(to)) throw IOException("rename $from")
        nodes[to] = nodes.remove(from) ?: throw IOException("rename $from: ENOENT")
    }

    override fun syncDir(dir: String) {
        log += "fsync-dir $dir"
    }

    override fun remove(path: String) {
        log += "remove $path"
        nodes.remove(path) ?: throw IOException("remove $path: ENOENT")
    }

    private companion object {
        var nextInode = 1L
    }
}
