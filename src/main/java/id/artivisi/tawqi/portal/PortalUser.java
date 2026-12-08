package id.artivisi.tawqi.portal;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

/**
 * A signed-in person: the Google identity plus the portal account it was admitted to.
 * {@link #roles()}: what the account may act as (a position, the admin role, or both), read at
 * login and again by {@link PortalSession} when a request is refused or a role is switched. Only the {@link #activeRole()} is granted as an authority, so a person with two
 * roles acts in one at a time and switches explicitly ({@link RoleController}).
 */
public class PortalUser extends DefaultOidcUser {

    public static final String ROLE = "ROLE_SIGNER";
    public static final String ADMIN_ROLE = "ROLE_ADMIN";

    /** What a portal user acts as. */
    public enum Role {
        SIGNER(ROLE), ADMIN(ADMIN_ROLE);

        private final String authority;

        Role(String authority) {
            this.authority = authority;
        }

        public String authority() {
            return authority;
        }
    }

    private final UUID accountId;
    private final String email;
    private final Set<Role> roles;
    private final Role activeRole;

    /** Use {@link #atLogin} or {@link #actingAs}; both check that {@code activeRole} is held. */
    private PortalUser(UUID accountId, String email, Set<Role> roles, Role activeRole, OidcIdToken idToken,
                       OidcUserInfo userInfo) {
        super(List.of(new SimpleGrantedAuthority(activeRole.authority())), idToken, userInfo, "sub");
        this.accountId = accountId;
        this.email = email;
        this.roles = Set.copyOf(roles);
        this.activeRole = activeRole;
    }

    /** At login: an official starts as signer, an admin without a position as admin. */
    public static PortalUser atLogin(UUID accountId, String email, boolean signer, boolean admin,
                                     OidcIdToken idToken, OidcUserInfo userInfo) {
        return new PortalUser(accountId, email, roles(email, signer, admin), signer ? Role.SIGNER : Role.ADMIN,
                idToken, userInfo);
    }

    /**
     * The same login with the roles the account holds now, e.g. after an admin appointed
     * themselves. The active role stays while it is held; otherwise the other role becomes active.
     */
    public PortalUser withRoles(boolean signer, boolean admin) {
        Set<Role> now = roles(email, signer, admin);
        Role active = now.contains(activeRole) ? activeRole : now.iterator().next();
        return new PortalUser(accountId, email, now, active, getIdToken(), getUserInfo());
    }

    private static Set<Role> roles(String email, boolean signer, boolean admin) {
        Set<Role> roles = EnumSet.noneOf(Role.class);
        if (signer) {
            roles.add(Role.SIGNER);
        }
        if (admin) {
            roles.add(Role.ADMIN);
        }
        if (roles.isEmpty()) {
            throw new IllegalArgumentException(email + " holds no position and is not an admin");
        }
        return roles;
    }

    /** The same login acting as {@code role}, which it must hold. */
    public PortalUser actingAs(Role role) {
        if (!roles.contains(role)) {
            throw new IllegalArgumentException(email + " cannot act as " + role + "; roles " + roles);
        }
        return new PortalUser(accountId, email, roles, role, getIdToken(), getUserInfo());
    }

    public Set<Role> roles() {
        return roles;
    }

    public Role activeRole() {
        return activeRole;
    }

    public boolean isSigner() {
        return activeRole == Role.SIGNER;
    }

    public boolean isAdmin() {
        return activeRole == Role.ADMIN;
    }

    public UUID accountId() {
        return accountId;
    }

    public String email() {
        return email;
    }
}
