package docvault.service.db;

/**
 * Who sends this request. The feature "account" gives the one bean of it (docs/spec/01, section
 * 12). Without a bean nobody is signed in.
 */
public interface SignedInUser {

    /** The "sub" of the login. Without a login it throws the refusal "login_required". */
    String requireSub();
}
