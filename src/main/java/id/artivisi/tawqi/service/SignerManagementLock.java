package id.artivisi.tawqi.service;

import id.artivisi.tawqi.config.TawqiProperties;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Applies {@code tawqi.portal.signer-management} to the admin pages. When holders are managed
 * externally, an admin change to a holder (appoint, end, rename, correct identifiers) needs an
 * emergency reason and is audited as {@value #ACTION}, so the client application can reconcile
 * afterwards; the admin API is not subject to the lock.
 */
@Service
public class SignerManagementLock {

    public static final String ACTION = "MANUAL_OVERRIDE";
    private static final Logger log = LoggerFactory.getLogger(SignerManagementLock.class);

    private final TawqiProperties properties;
    private final AuditService auditService;

    public SignerManagementLock(TawqiProperties properties, AuditService auditService) {
        this.properties = properties;
        this.auditService = auditService;
    }

    public boolean external() {
        return properties.portal().signerManagementExternal();
    }

    /**
     * Runs {@code change}. When locked, refuses without {@code emergencyReason} and records the
     * override after the change succeeded.
     */
    public <T> T guarded(String what, String entityType, UUID entityId, String emergencyReason, String actor,
                         String ipAddress, Supplier<T> change) {
        if (!external()) {
            return change.get();
        }
        if (emergencyReason == null || emergencyReason.isBlank()) {
            throw new Exceptions.InvalidRequestException("emergencyReason", "Holders are managed by the client "
                    + "application and pushed through the admin API. Enter the emergency reason to change them "
                    + "here; the change is logged for reconciliation.");
        }
        T result = change.get();
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("change", what);
        details.put("reason", emergencyReason.trim());
        auditService.log(entityType, entityId, ACTION, actor, details, ipAddress);
        log.warn("Manual override of {} by {}: {}", LogText.clean(what), LogText.clean(actor),
                LogText.clean(emergencyReason.trim()));
        return result;
    }
}
