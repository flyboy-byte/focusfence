package app.focusfence.server

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files

/** Read-only comparison against a newer, authoritative copy of this server's authorization state. */
object RestoreAccessCheck {
    private val json = Json { ignoreUnknownKeys = true }

    fun command(args: List<String>, now: Long, out: (String) -> Unit): Int {
        if (args.size != 2 || args.any { it.isBlank() }) {
            out("usage: admin verify-restore-access <staged-restore> <current-authority>")
            return 2
        }
        val blockers = compare(File(args[0]), File(args[1]), now)
        blockers.forEach(out)
        out(if (blockers.isEmpty()) "No restored access exceeds the supplied authorization copy." else "Restore access check failed. Keep the staged server isolated.")
        return if (blockers.isEmpty()) 0 else 1
    }

    fun compare(candidate: File, authority: File, now: Long): List<String> {
        val separate = runCatching { !Files.isSameFile(candidate.toPath(), authority.toPath()) }.getOrDefault(false)
        if (!separate) return listOf("Supply two separate, readable directories.")
        val restored = runCatching { read(candidate, now) }.getOrElse { return listOf("The staged authorization state is missing or unreadable.") }
        val current = runCatching { read(authority, now) }.getOrElse { return listOf("The current authorization state is missing or unreadable.") }

        val blockers = mutableListOf<String>()
        for ((kind, restoredGrants) in restored.grants) {
            val extra = (restoredGrants - current.grants[kind].orEmpty()).size
            if (extra > 0) blockers += "$kind: $extra restored grant(s) absent from the current state."
        }
        if (restored.codes.isEmpty() && current.codes.isNotEmpty()) blockers += "Restore would remove per-code enrollment requirements."
        for (code in restored.codes.filter { !it.revoked && (it.expiresMs == 0L || it.expiresMs >= now) &&
            (it.maxUses == 0 || it.maxUses > it.uses) }) {
            val match = current.codes.singleOrNull { it.id == code.id && it.hash == code.hash }
            if (match == null || match.revoked || extends(code.expiresMs, match.expiresMs) ||
                (match.maxUses > 0 && (code.maxUses == 0 || code.maxUses - code.uses > match.maxUses - match.uses))) {
                blockers += "Enrollment code restores availability or increases its remaining lifetime or uses."
            }
        }
        if (restored.admins != current.admins) blockers += "Administrator authentication state differs. Reconcile it separately."
        return blockers
    }

    private fun extends(restoredExpiry: Long, currentExpiry: Long) =
        currentExpiry != 0L && (restoredExpiry == 0L || restoredExpiry > currentExpiry)

    private data class Snapshot(
        val grants: Map<String, Set<List<String>>>,
        val codes: List<EnrollCodes.Code>,
        val admins: Map<String, Admin.Rec>,
    )

    private fun read(root: File, now: Long): Snapshot {
        require(root.isDirectory)
        val devices = records(File(root, "devices"), Store.Device.serializer(), Store.Device::id)
        val groupsDir = File(root, "groups")
        val groups = if (Files.notExists(groupsDir.toPath())) emptyList()
            else records(groupsDir, Store.Group.serializer(), Store.Group::id)
        val grants = linkedMapOf<String, MutableSet<List<String>>>()
        fun add(kind: String, vararg values: String) {
            check(grants.getOrPut(kind) { mutableSetOf() }.add(values.toList()))
        }
        for (device in devices) {
            add("Enrolled phone", device.id, device.publicKeySpki)
            for (partner in device.partners) {
                add("Partner link", device.id, partner.id, partner.token)
                if (partner.email.isNotEmpty()) add("Partner email", device.id, partner.id, partner.email)
                for (reader in partner.devices) {
                    add("Partner device", device.id, partner.id, reader.id, reader.kind, reader.publicKeySpki)
                    if (reader.sealed != null) add("Sealed partner device", device.id, partner.id, reader.id)
                }
                for (group in partner.groupIds) add("Group report access", device.id, partner.id, partner.memberDeviceId, group)
                if (partner.enrolledDeviceId.isNotEmpty()) {
                    add("Partner-enrollment association", device.id, partner.id, partner.enrolledDeviceId)
                } else {
                    add("Unused partner-enrollment link", device.id, partner.id, partner.token)
                }
            }
            for (invite in device.invites.filter { it.expiresMs > now }) {
                add("Owner invite", device.id, invite.id, invite.codeHash, invite.linkHash, invite.email, invite.expiresMs.toString())
            }
        }
        for (group in groups) {
            for (member in group.members) add("Group membership", group.id, member.deviceId)
            if (group.codeOpen(now)) add("Group join code", group.id, group.codeHash, group.codeExpiresMs.toString())
        }
        val admins = readOptional(File(root, "admin.json"), MapSerializer(String.serializer(), Admin.Rec.serializer()), emptyMap())
        val links = readOptional(File(root, "admin-links.json"), ListSerializer(AdminLinks.Link.serializer()), emptyList())
        for (link in links.filter { it.expiresMs > now }) add("Administrator sign-in link", link.hash, link.email, link.expiresMs.toString())
        return Snapshot(grants, EnrollCodes(File(root, "codes.json")).list(), admins)
    }

    private fun <T> readOptional(file: File, serializer: KSerializer<T>, default: T): T =
        if (Files.notExists(file.toPath())) default else json.decodeFromString(serializer, file.readText())

    private fun <T> records(dir: File, serializer: KSerializer<T>, id: (T) -> String): List<T> =
        checkNotNull(dir.listFiles()).filter { it.name.endsWith(".json") }.map { file ->
            json.decodeFromString(serializer, file.readText()).also { check(id(it) == file.nameWithoutExtension) }
        }
}
