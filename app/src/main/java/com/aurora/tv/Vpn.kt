package com.aurora.tv

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

/** Detecta automáticamente si hay una VPN activa y se actualiza al conectarla o desconectarla. */
object Vpn {
    @Suppress("DEPRECATION")
    fun activa(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.allNetworks.any { n -> cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }
}

@Composable
fun rememberVpnState(): State<Boolean> {
    val ctx = LocalContext.current
    val state = remember { mutableStateOf(Vpn.activa(ctx)) }
    DisposableEffect(Unit) {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { state.value = Vpn.activa(ctx) }
            override fun onLost(network: Network) { state.value = Vpn.activa(ctx) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { state.value = Vpn.activa(ctx) }
        }
        // Escucha todas las redes (incluidas las VPN)
        val req = android.net.NetworkRequest.Builder()
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(req, cb) }
        onDispose { runCatching { cm.unregisterNetworkCallback(cb) } }
    }
    return state
}
