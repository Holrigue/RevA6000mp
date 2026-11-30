/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 */
package com.reva6000mp.web;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;

/**
 * Découverte de l'adresse IPv4 à présenter à l'utilisateur. Purement java.net :
 * fonctionne que le boîtier soit point d'accès (Wi-Fi Direct) ou client d'un réseau,
 * sans dépendre de WifiManager. Les adresses de boucle locale et lien-local sont écartées.
 */
public final class NetUtil {
    private NetUtil() {}

    /** Toutes les IPv4 utilisables, interfaces montées, hors loopback et 169.254.x. */
    public static List<String> ipv4Addresses() {
        List<String> out = new ArrayList<String>();
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            if (ifs == null) return out;
            while (ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                try {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                } catch (Throwable t) {
                    // isUp/isLoopback peuvent manquer sur de vieux runtimes : on continue l'inspection.
                }
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                    String host = a.getHostAddress();
                    if (host == null) continue;
                    int pct = host.indexOf('%');
                    if (pct >= 0) host = host.substring(0, pct);
                    if (isIpv4(host)) out.add(host);
                }
            }
        } catch (Throwable t) {
            // Enumération indisponible : on renverra une liste vide, l'appelant gère.
        }
        return out;
    }

    /** La « meilleure » IPv4 à afficher : réseau privé d'abord, sinon la première trouvée, sinon null. */
    public static String bestIpv4() {
        List<String> all = ipv4Addresses();
        for (int i = 0; i < all.size(); i++) {
            if (isPrivate(all.get(i))) return all.get(i);
        }
        return all.isEmpty() ? null : all.get(0);
    }

    static boolean isIpv4(String s) {
        String[] p = s.split("\\.", -1);
        if (p.length != 4) return false;
        for (int i = 0; i < 4; i++) {
            if (p[i].length() == 0 || p[i].length() > 3) return false;
            for (int j = 0; j < p[i].length(); j++) {
                char c = p[i].charAt(j);
                if (c < '0' || c > '9') return false;
            }
            int v = Integer.parseInt(p[i]);
            if (v < 0 || v > 255) return false;
        }
        return true;
    }

    /** Plages RFC 1918 : 10/8, 172.16/12, 192.168/16. */
    static boolean isPrivate(String ip) {
        if (!isIpv4(ip)) return false;
        String[] p = ip.split("\\.", -1);
        int a = Integer.parseInt(p[0]), b = Integer.parseInt(p[1]);
        if (a == 10) return true;
        if (a == 172 && b >= 16 && b <= 31) return true;
        if (a == 192 && b == 168) return true;
        return false;
    }
}
