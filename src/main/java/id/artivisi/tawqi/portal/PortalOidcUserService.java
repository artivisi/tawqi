package id.artivisi.tawqi.portal;

import id.artivisi.tawqi.config.TawqiProperties;
import id.artivisi.tawqi.domain.PortalAccount;
import id.artivisi.tawqi.service.PortalAccountService;
import id.artivisi.tawqi.service.PortalAccountService.LoginRefusedException;
import id.artivisi.tawqi.service.PortalAccountService.OidcIdentity;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserRequest;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Admits an OIDC login (registration {@code sso}) to the portal. Spring Security has already validated the ID token
 * (signature, issuer, audience, expiry, nonce); the claims are then checked by
 * {@link PortalAccountService#admit}. A refusal carries its reason as the OAuth2 error code.
 */
public class PortalOidcUserService extends OidcUserService {

    private final PortalAccountService accountService;
    private final TawqiProperties.Sso sso;

    public PortalOidcUserService(PortalAccountService accountService, TawqiProperties.Sso sso) {
        this.accountService = accountService;
        this.sso = sso;
    }

    @Override
    public OidcUser loadUser(OidcUserRequest userRequest) {
        OidcUser oidc = super.loadUser(userRequest);
        OidcIdentity identity = new OidcIdentity(oidc.getSubject(), oidc.getEmail(), oidc.getEmailVerified(),
                sso.checksDomainClaim() ? oidc.getClaimAsString(sso.domainClaim()) : null);
        try {
            PortalAccount account = accountService.admit(identity, clientIp());
            return PortalUser.atLogin(account.getId(), account.getEmail(), accountService.holdsPosition(account.getId()),
                    account.isAdmin(), oidc.getIdToken(), oidc.getUserInfo());
        } catch (LoginRefusedException e) {
            throw new OAuth2AuthenticationException(new OAuth2Error(e.reason().name()), e.getMessage());
        }
    }

    private static String clientIp() {
        HttpServletRequest request = ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
                .getRequest();
        return request.getRemoteAddr();
    }
}
