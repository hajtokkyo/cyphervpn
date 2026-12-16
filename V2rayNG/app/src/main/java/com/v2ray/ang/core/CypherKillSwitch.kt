package com.v2ray.ang.core

/**
 * Cypher kill switch: what happens when the tunnel goes down.
 *
 * Android has no in-app API to block traffic once a VpnService stops — the
 * only OS-level block is the system "Always-on VPN" + "Block connections
 * without VPN" setting, which the user must enable by hand. What the app CAN
 * do, and what this switch does, is refuse to stop: when the switch is on and
 * the tunnel drops (the Aether core exits, the exit-IP check fails, a reload
 * fails, or the user taps disconnect), the daemon stops the cores but keeps
 * the VpnService foreground with the TUN interface up and nothing reading it,
 * so packets routed into the tunnel are dropped instead of going direct. The
 * service stays in that blocked state until the user reconnects (restart) or
 * turns the switch off (which stops the service and restores direct internet).
 *
 * Limits, stated plainly: if Android kills the service process, or the user
 * revokes the VPN permission, the interface is gone and traffic flows direct
 * — only the system Always-on setting covers those cases. The switch is OFF
 * by default and covers VPN mode only; proxy-only and root mode stop as before.
 *
 * The decisions here are pure functions of the switch state, so the unit
 * tests pin the semantics without a device.
 */
object CypherKillSwitch {

    /** An unexpected tunnel loss blocks traffic instead of stopping, when the switch is on. */
    fun shouldBlockOnUnexpectedDrop(killSwitchEnabled: Boolean): Boolean = killSwitchEnabled

    /**
     * A user tap on disconnect blocks too, when the switch is on: a kill switch
     * that let the user leak by tapping disconnect would be a decoration.
     * Turning the switch OFF while blocked stops the service for real.
     */
    fun shouldBlockOnUserStop(killSwitchEnabled: Boolean): Boolean = killSwitchEnabled

    /** A restart is a reconnect, not a stop: it always tears the service down and starts it again. */
    fun restartBypassesBlock(): Boolean = true
}
