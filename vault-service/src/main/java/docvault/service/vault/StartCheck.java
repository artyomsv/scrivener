package docvault.service.vault;

import docvault.service.vault.CheckRules.Request;
import docvault.service.web.FieldCode;
import docvault.service.web.FieldFault;
import docvault.service.web.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

/**
 * The body of POST /api/vault/checks (docs/spec/03, section 9.1). It has no field for a code or a
 * key.
 *
 * @param methodId needed for ENROL_METHOD and TEST_METHOD. For the others, the service takes the
 *     active method of the kind
 */
@Schema(requiredProperties = {"purpose", "methodKind"})
public record StartCheck(CheckPurpose purpose, MethodKind methodKind, UUID methodId) {

    Request request() {
        List<FieldFault> missing = new ArrayList<>();
        if (purpose == null) {
            missing.add(new FieldFault("purpose", FieldCode.REQUIRED));
        }
        if (methodKind == null) {
            missing.add(new FieldFault("methodKind", FieldCode.REQUIRED));
        }
        if (purpose != null && purpose.needsNamedMethod() && methodId == null) {
            missing.add(new FieldFault("methodId", FieldCode.REQUIRED));
        }
        if (!missing.isEmpty()) {
            throw Refusal.ofFields(missing);
        }
        return new Request(purpose, methodKind, Optional.ofNullable(methodId).map(MethodId::new));
    }
}
