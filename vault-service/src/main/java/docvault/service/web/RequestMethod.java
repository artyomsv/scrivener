package docvault.service.web;

/** The methods that the log can name. The client chooses the text, so no other text is written. */
enum RequestMethod {
    GET,
    HEAD,
    POST,
    PUT,
    PATCH,
    DELETE,
    OPTIONS,
    OTHER;

    static RequestMethod of(String name) {
        for (RequestMethod method : values()) {
            if (method.name().equals(name)) {
                return method;
            }
        }
        return OTHER;
    }
}
