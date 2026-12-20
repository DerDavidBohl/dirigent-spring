package org.davidbohl.dirigent.auth.token.dto;

import java.time.Instant;
import java.util.Set;

public record MachineTokenCreateRequest(String name, Set<String> permissions, Instant expiresAt) {
}