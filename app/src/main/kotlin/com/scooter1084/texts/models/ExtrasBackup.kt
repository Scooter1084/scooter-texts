package com.scooter1084.texts.models

import kotlinx.serialization.Serializable

/**
 * Scooter Texts' own extras saved alongside the texts in a backup: nicknames and starred texts.
 * Stars are matched back to their texts by time and wording, because texts get new numbers when restored.
 */
@Serializable
data class ExtrasBackup(
    val nicknames: Map<String, String> = emptyMap(),
    val stars: List<StarBackup> = emptyList(),
    override val backupType: BackupType = BackupType.EXTRAS,
) : MessagesBackup()

@Serializable
data class StarBackup(
    val isMms: Boolean,
    /** When the text was sent or received, in seconds. */
    val date: Int,
    val body: String,
    val who: String,
    val starredAt: Long,
)
