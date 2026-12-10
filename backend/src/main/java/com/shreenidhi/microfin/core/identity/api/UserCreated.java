package com.shreenidhi.microfin.core.identity.api;

/** Response returned once when creating a user, containing the generated temporary password. */
public record UserCreated(UserDetail user, String temporaryPassword) {
}

