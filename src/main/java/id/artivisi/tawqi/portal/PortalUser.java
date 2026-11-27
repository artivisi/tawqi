package id.artivisi.tawqi.portal;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/**
 * A signed-in person: the Google identity plus the portal account it was admitted to.
 * {@link #ROLE} when the account holds a position, {@link #ADMIN_ROLE} when it is an admin;
 * both are fixed at login.
 */
public class PortalUser extends DefaultOidcUser {

    public static final String ROLE = "ROLE_SIGNER";
    public static final String ADMIN_ROLE = "ROLE_ADMIN";

    private final UUID accountId;
    private final String email;

    public PortalUser(UUID accountId, String email, boolean signer, boolean admin, OidcIdToken idToken,
                      OidcUserInfo userInfo) {
        super(authorities(signer, admin), idToken, userInfo, "sub");
        this.accountId = accountId;
        this.email = email;
    }

    private static List<SimpleGrantedAuthority> authorities(boolean signer, boolean admin) {
        List<SimpleGrantedAuthority> list = new ArrayList<>();
        if (signer) {
            list.add(new SimpleGrantedAuthority(ROLE));
        }
        if (admin) {
            list.add(new SimpleGrantedAuthority(ADMIN_ROLE));
        }
        return list;
    }

    public boolean isSigner() {
        return getAuthorities().stream().anyMatch(a -> ROLE.equals(a.getAuthority()));
    }

    public boolean isAdmin() {
        return getAuthorities().stream().anyMatch(a -> ADMIN_ROLE.equals(a.getAuthority()));
    }

    public UUID accountId() {
        return accountId;
    }

    public String email() {
        return email;
    }
}
