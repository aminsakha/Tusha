package com.example.tusha.data.sms

import java.security.MessageDigest

// The provider row ID distinguishes separate deliveries even when their content and times agree.
fun providerSmsKey(providerId: Long, sender: String, receivedAt: Long, body: String): String =
    "$providerId:$receivedAt:${smsDigest(sender, body)}"

fun smsDigest(sender: String, body: String): String {
    val bytes = "${normalizeSender(sender)}\u0000${body.replace("\r\n", "\n")}".toByteArray(Charsets.UTF_8)
    return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
