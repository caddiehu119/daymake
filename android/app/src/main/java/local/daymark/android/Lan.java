package local.daymark.android;

import android.net.Uri;

/** 只放行私网 IPv4 地址，避免明文请求发往公网。 */
final class Lan {
    private Lan() {}

    static boolean isPrivate(String host) {
        if (host == null || !host.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false;
        String[] s = host.split("\\.");
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) {
            n[i] = Integer.parseInt(s[i]);
            if (n[i] > 255) return false;
        }
        return n[0] == 10 || (n[0] == 192 && n[1] == 168) || (n[0] == 172 && n[1] >= 16 && n[1] <= 31);
    }

    static boolean validPort(int port) {
        return port >= 1024 && port <= 65535;
    }

    /** "ip:port" */
    static boolean isEndpoint(String address) {
        if (address == null) return false;
        int colon = address.indexOf(':');
        if (colon < 0 || !address.substring(colon + 1).matches("\\d{4,5}")) return false;
        return isPrivate(address.substring(0, colon)) && validPort(Integer.parseInt(address.substring(colon + 1)));
    }

    static boolean isStudyUrl(Uri uri) {
        return "http".equals(uri.getScheme()) && uri.getUserInfo() == null
                && isPrivate(uri.getHost()) && validPort(uri.getPort());
    }
}
