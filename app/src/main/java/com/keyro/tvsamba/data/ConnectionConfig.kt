package com.keyro.tvsamba.data

data class ConnectionConfig(
    val host: String,
    val port: Int,
    val share: String,
    val username: String,
    val password: String,
) {
    val connectionKey: String
        get() = "${host.trim().lowercase()}:$port/${share.trim().lowercase()}"

    val uncPath: String
        get() = "\\\\${host.trim()}\\${share.trim()}"

    override fun toString(): String {
        return "ConnectionConfig(host='$host', port=$port, share='$share', username='$username', password='***')"
    }
}
