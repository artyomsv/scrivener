package docvault.service.db;

/**
 * Who sends this request. CurrentUser of the feature "account" is the one bean of it (docs/spec/01,
 * section 12).
 */
public interface SignedInUser {

    /** The "sub" of the login. Without a login it throws the refusal "login_required". */
    String requireSub();
}
