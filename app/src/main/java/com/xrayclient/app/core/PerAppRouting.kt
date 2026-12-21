package com.xrayclient.app.core

/** Два независимых списка приложений: через VPN и напрямую (без VPN). */
data class PerAppSelection(
    val vpn: Set<String> = emptySet(),
    val direct: Set<String> = emptySet()
) {
    /** Если список «Через VPN» не пуст, через VPN идут только его приложения. */
    val allowlist: Boolean get() = vpn.isNotEmpty()

    fun toggle(pkg: String, toVpn: Boolean): PerAppSelection =
        if (toVpn) copy(
            vpn = if (pkg in vpn) vpn - pkg else vpn + pkg,
            direct = direct - pkg
        ) else copy(
            direct = if (pkg in direct) direct - pkg else direct + pkg,
            vpn = vpn - pkg
        )

    fun selectAll(pkgs: Collection<String>, toVpn: Boolean): PerAppSelection =
        if (toVpn) copy(vpn = vpn + pkgs, direct = direct - pkgs.toSet())
        else copy(direct = direct + pkgs, vpn = vpn - pkgs.toSet())

    fun clearList(toVpn: Boolean): PerAppSelection =
        if (toVpn) copy(vpn = emptySet()) else copy(direct = emptySet())
}
