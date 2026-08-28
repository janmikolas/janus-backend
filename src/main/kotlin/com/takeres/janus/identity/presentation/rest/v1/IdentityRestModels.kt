package com.takeres.janus.identity.presentation.rest.v1

import com.fasterxml.jackson.annotation.JsonProperty
import com.takeres.janus.identity.domain.UserAccount

class RegisterUserRequest {
    var email: String? = null

    @field:JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    var password: String? = null

    override fun toString(): String = "RegisterUserRequest(email=$email, password=<redacted>)"
}

data class UserResponse(
    val id: String,
    val email: String,
) {
    companion object {
        fun from(account: UserAccount): UserResponse =
            UserResponse(
                id = account.id.toString(),
                email = account.email.value,
            )
    }
}

data class IdentityErrorResponse(
    val code: String,
    val message: String,
)
