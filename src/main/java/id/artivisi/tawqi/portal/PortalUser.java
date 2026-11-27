package id.artivisi.tawqi.portal;

import java.util.List;
import java.util.UUID;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/** A signed-in official: the Google identity plus the portal account it was admitted to. */
public class PortalUser extends DefaultOidcUser {

    public static final String ROLE = "ROLE_SIGNER";

    private final UUID accountId;
    private final String email;

    public PortalUser(UUID accountId, String email, OidcIdToken idToken, OidcUserInfo userInfo) {
        super(List.of(new SimpleGrantedAuthority(ROLE)), idToken, userInfo, "sub");
        this.accountId = accountId;
        this.email = email;
    }

    public UUID accountId() {
        return accountId;
    }

    public String email() {
        return email;
    }
}
