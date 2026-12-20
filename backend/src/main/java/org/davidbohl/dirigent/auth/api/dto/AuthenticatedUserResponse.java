package org.davidbohl.dirigent.auth.api.dto;

public record AuthenticatedUserResponse(String username, boolean apiToken) {
}