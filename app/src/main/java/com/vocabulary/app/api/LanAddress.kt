package com.vocabulary.app.api

import java.net.Inet4Address
import java.net.NetworkInterface

/** 取本机在局域网里的 IPv4 地址，供界面展示和电脑端填写 */
object LanAddress {

    fun currentIpv4(): String? = try {
        NetworkInterface.getNetworkInterfaces()
            .toList()
            .asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList().asSequence() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    } catch (_: Exception) {
        null
    }
}
