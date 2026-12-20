package org.davidbohl.dirigent.secrets.model;

import java.util.List;

public record SecretDto(String key, String environmentVariable, String value, List<String> deployments,
        SecretValueStatus valueStatus) {
}

