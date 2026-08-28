package com.takeres.janus.identity.infrastructure.persistence

import com.takeres.janus.identity.application.EmailAlreadyRegisteredException
import com.takeres.janus.identity.application.port.UserAccountRepository
import com.takeres.janus.identity.domain.UserAccount
import io.quarkus.hibernate.orm.panache.kotlin.PanacheRepositoryBase
import jakarta.enterprise.context.ApplicationScoped
import jakarta.persistence.PersistenceException
import org.hibernate.exception.ConstraintViolationException
import java.util.UUID

@ApplicationScoped
class PostgresUserAccountRepository :
    PanacheRepositoryBase<UserAccountJpaEntity, UUID>,
    UserAccountRepository {
    override fun existsByNormalizedEmail(email: String): Boolean = count("normalizedEmail", email) > 0

    override fun findByNormalizedEmail(email: String): UserAccount? =
        find("normalizedEmail", email)
            .firstResult()
            ?.let(UserAccountPersistenceMapper::toDomain)

    override fun create(account: UserAccount) {
        try {
            persistAndFlush(UserAccountPersistenceMapper.toEntity(account))
        } catch (exception: PersistenceException) {
            if (exception.causedByNormalizedEmailConstraint()) {
                throw EmailAlreadyRegisteredException()
            }
            throw exception
        }
    }

    private fun Throwable.causedByNormalizedEmailConstraint(): Boolean {
        var cause: Throwable? = this
        while (cause != null) {
            if (cause is ConstraintViolationException && cause.constraintName == NORMALIZED_EMAIL_CONSTRAINT) {
                return true
            }
            cause = cause.cause
        }
        return false
    }

    private companion object {
        const val NORMALIZED_EMAIL_CONSTRAINT = "uq_user_accounts_normalized_email"
    }
}
