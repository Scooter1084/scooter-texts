package com.scooter1084.texts.models

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class BackupType {
    @SerialName("sms")
    SMS,

    @SerialName("mms")
    MMS,

    @SerialName("scooter_extras")
    EXTRAS,
}
