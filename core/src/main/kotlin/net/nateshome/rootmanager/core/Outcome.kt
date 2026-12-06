package net.nateshome.rootmanager.core

/** Why an operation did not work. Messages are short and safe to show. */
sealed interface OpError {
    val message: String

    /** The engine or framework does not offer this operation (capability missing). */
    data class Unsupported(val what: String) : OpError {
        override val message get() = "Not supported: $what"
    }

    /** The engine or framework is not installed or not running. */
    data class NotInstalled(val what: String) : OpError {
        override val message get() = "$what is not installed"
    }

    /** The engine or framework is installed but its service is not running. */
    data class NotRunning(val what: String) : OpError {
        override val message get() = "$what is not running"
    }

    /** An argument failed validation before any command was built. */
    data class InvalidInput(override val message: String) : OpError

    /** A command ran and returned a non-zero exit code. */
    data class CommandFailed(val exitCode: Int, val stderr: String) : OpError {
        override val message get() = stderr.lineSequence().firstOrNull { it.isNotBlank() }
            ?.let { "$it (exit $exitCode)" } ?: "Command failed (exit $exitCode)"
    }

    /** The data source does not exist on this setup (a log nobody writes), as opposed to being empty. */
    data class Unavailable(val what: String) : OpError {
        override val message get() = "$what is not available"
    }

    /** Output could not be understood. */
    data class BadOutput(override val message: String) : OpError

    /** Root shell could not be started or was denied. */
    data class NoRoot(override val message: String = "Root access is not available") : OpError

    data class Failed(override val message: String) : OpError
}

/** Result of a suspend operation. Never throws for expected failures. */
sealed interface Outcome<out T> {
    data class Ok<out T>(val value: T) : Outcome<T>
    data class Err(val error: OpError) : Outcome<Nothing>

    val isOk: Boolean get() = this is Ok

    fun getOrNull(): T? = (this as? Ok)?.value
    fun errorOrNull(): OpError? = (this as? Err)?.error

    fun getOrThrow(): T = when (this) {
        is Ok -> value
        is Err -> throw OpException(error)
    }

    companion object {
        fun <T> ok(value: T): Outcome<T> = Ok(value)
        fun err(error: OpError): Outcome<Nothing> = Err(error)
        val unit: Outcome<Unit> = Ok(Unit)
    }
}

class OpException(val error: OpError) : RuntimeException(error.message)

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Ok -> Outcome.Ok(transform(value))
    is Outcome.Err -> this
}

inline fun <T, R> Outcome<T>.flatMap(transform: (T) -> Outcome<R>): Outcome<R> = when (this) {
    is Outcome.Ok -> transform(value)
    is Outcome.Err -> this
}

inline fun <T, R> Outcome<T>.fold(onOk: (T) -> R, onErr: (OpError) -> R): R = when (this) {
    is Outcome.Ok -> onOk(value)
    is Outcome.Err -> onErr(error)
}
