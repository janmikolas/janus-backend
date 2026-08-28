package com.takeres.janus.identity.application

sealed class IdentityApplicationException(
    val code: String,
    override val message: String,
) : RuntimeException(message)

class InvalidRegistrationException(
    message: String,
) : IdentityApplicationException("invalid_registration", message)

class EmailAlreadyRegisteredException :
    IdentityApplicationException(
        "email_already_registered",
        "Účet s tímto e-mailem již existuje.",
    )
