package docvault.service.vault;

/** The user and the login that a check belongs to. */
record CheckOwner(String sub, String sid) {

    /** Both values name a person or a login, so no log line shows them. */
    @Override
    public String toString() {
        return "CheckOwner[]";
    }
}
