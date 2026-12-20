package org.davidbohl.dirigent.auth.api.dto;

public record AuthOptionsResponse(boolean oidcEnabled, String oidcLoginPath, boolean localLoginEnabled) {
}