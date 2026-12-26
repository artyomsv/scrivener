package docvault.service.session;

/** All that is kept of the user agent (docs/spec/01, section 10.2). */
public enum DeviceType {
    DESKTOP,
    PHONE,
    TABLET,
    OTHER;

    /**
     * Only a help for the person who reads the list of sessions. Nothing is decided by it, because
     * a browser can send any text. A new iPad says that it is a Mac.
     *
     * @param userAgent the header of the request, or null
     */
    static DeviceType of(String userAgent) {
        if (userAgent == null) {
            return OTHER;
        }
        if (userAgent.contains("iPad")) {
            return TABLET;
        }
        if (userAgent.contains("iPhone")) {
            return PHONE;
        }
        if (userAgent.contains("Android")) {
            return userAgent.contains("Mobile") ? PHONE : TABLET;
        }
        boolean desktop =
                userAgent.contains("Windows NT")
                        || userAgent.contains("Macintosh")
                        || userAgent.contains("CrOS")
                        || userAgent.contains("Linux");
        return desktop ? DESKTOP : OTHER;
    }
}
