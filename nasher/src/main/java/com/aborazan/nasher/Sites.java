package com.aborazan.nasher;

/**
 * 🌐 The sites one ad can go up on. Haraj is the one Nasher publishes to by itself today; the others open in
 * Nasher's browser (sign in once) and each ad keeps its link and state there, until publishing is wired for them.
 */
final class Sites {
    private Sites() {}

    static final class Site {
        final String key, name, home, host;
        Site(String key, String name, String home, String host) { this.key = key; this.name = name; this.home = home; this.host = host; }
    }

    static final Site HARAJ = new Site("haraj", "حراج", "https://haraj.com.sa/", "haraj.com.sa");
    static final Site[] ALL = {
            HARAJ,
            new Site("mstaml", "مستعمل", "https://www.mstaml.com/", "mstaml.com"),
            new Site("opensooq", "السوق المفتوح", "https://sa.opensooq.com/ar", "opensooq.com"),
            new Site("dubizzle", "دوبيزل", "https://www.dubizzle.sa/ar/", "dubizzle.sa"),
    };

    /** The sites other than Haraj. */
    static Site[] others() {
        Site[] o = new Site[ALL.length - 1];
        System.arraycopy(ALL, 1, o, 0, o.length);
        return o;
    }

    static Site get(String key) { for (Site s : ALL) if (s.key.equals(key)) return s; return null; }

    /** The site a page belongs to, or null. */
    static Site of(String url) {
        if (url == null) return null;
        String u = url.toLowerCase(java.util.Locale.ROOT);
        int i = u.indexOf("://");
        String host = i < 0 ? u : u.substring(i + 3);
        int j = host.indexOf('/');
        if (j >= 0) host = host.substring(0, j);
        for (Site s : ALL) if (host.equals(s.host) || host.endsWith("." + s.host)) return s;
        return null;
    }

    static String[] names() {
        String[] n = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) n[i] = "🌐 " + ALL[i].name;
        return n;
    }
}
