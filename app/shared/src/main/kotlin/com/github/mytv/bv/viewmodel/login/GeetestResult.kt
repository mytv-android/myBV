package com.github.mytv.bv.viewmodel.login

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GeetestResult(
    @SerialName("geetest_challenge")
    val geetestChallenge: String,
    @SerialName("geetest_validate")
    val geetestValidate: String,
    @SerialName("geetest_seccode")
    val geetestSeccode: String
)
