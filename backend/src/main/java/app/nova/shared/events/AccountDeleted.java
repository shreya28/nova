package app.nova.shared.events;

import java.util.UUID;

/** Published when an account is deleted, so modules can erase data that lives outside the database (files, caches). */
public record AccountDeleted(UUID userId) {}
