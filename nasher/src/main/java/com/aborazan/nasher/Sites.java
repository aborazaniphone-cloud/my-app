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
    /** 3.0: Haraj only (he asked). The others' code stays, off: add a Site here to bring one back. */
    static final Site[] ALL = { HARAJ };

    /** What 2.6–2.9 kept for the sites that are gone: learnt steps' name prefixes. */
    static final String[] GONE = { "مستعمل: ", "السوق المفتوح: ", "دوبيزل: " };

    static boolean many() { return ALL.length > 1; }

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

    /** A page that is one ad on that site (the page an ad lands on after publishing). */
    static boolean isAdUrl(Site s, String url) {
        if (url == null || of(url) != s) return false;
        if (s == HARAJ) return Ad.isAdUrl(url);
        String u = url.split("\\?")[0];
        switch (s.key) {
            case "mstaml": return u.contains("/product/");                     // mstaml.com/…/product/…
            case "opensooq": return u.matches(".*/search/\\d{5,}.*");         // sa.opensooq.com/ar/search/283300380
            case "dubizzle": return u.matches(".*(/ad/|-ID\\d|/\\d{6,}).*");
            default: return false;
        }
    }

    /** «مستعمل: » before the name of steps learnt on that site (Haraj's have none). */
    static String prefix(Site s) { return s == HARAJ ? "" : s.name + ": "; }

    static String[] names() {
        String[] n = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) n[i] = "🌐 " + ALL[i].name;
        return n;
    }
}
