package com.rubricai.auth.security;

import com.rubricai.common.error.NotFoundException;
import java.util.UUID;

/**
 * Reusable ownership check. A resource that belongs to someone else is reported exactly like one that
 * does not exist (404, same message), so a caller cannot probe other users' ids. A wrong <em>role</em>
 * is a different matter: that is 403 and is decided earlier, by {@code @PreAuthorize} on the controller.
 */
public final class Ownership {

    private Ownership() {
    }

    /** @throws NotFoundException unless {@code caller} is the owner */
    public static void requireOwner(UUID ownerId, AuthenticatedUser caller, String resource) {
        if (caller == null || !caller.id().equals(ownerId)) {
            throw notFound(resource);
        }
    }

    /** The one 404 used for both "missing" and "not yours". */
    public static NotFoundException notFound(String resource) {
        return new NotFoundException(resource + " not found");
    }
}
