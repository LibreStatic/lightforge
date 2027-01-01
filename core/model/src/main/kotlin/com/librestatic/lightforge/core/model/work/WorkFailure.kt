package com.librestatic.lightforge.core.model.work

import java.io.FileNotFoundException
import java.io.IOException

/** Why a long job really cannot go on. Being closed or killed is not one of them. */
enum class WorkFailure {
    NoSpace,
    NoMemory,
    SourceMissing,
    SourceDamaged,
    NoAccess,
    /** It took the app down again and again at the same point. */
    KeepsCrashing,
    /** This device or this format cannot do what was asked. */
    Unsupported,
    Unknown,
}

/** A failure whose reason is already known. */
class WorkFailedException(val failure: WorkFailure, message: String, cause: Throwable? = null) : IOException(message, cause)

/** There is not enough room; [missingBytes] more are needed. */
class NotEnoughSpaceException(val missingBytes: Long) : IOException("$missingBytes more bytes are needed")

/** The reason behind [failure], looking through its causes. */
fun workFailureOf(failure: Throwable): WorkFailure {
    val causes = generateSequence(failure) { it.cause }.take(16).toList()
    causes.firstNotNullOfOrNull { (it as? WorkFailedException)?.failure }?.let { return it }
    // An open that fails for lack of space also arrives as "file not found", so space goes first.
    if (causes.any { it is NotEnoughSpaceException || it.mentions("ENOSPC") || it.mentions("No space left") || it.mentions("EDQUOT") }) {
        return WorkFailure.NoSpace
    }
    if (causes.any { it is OutOfMemoryError || it.mentions("ENOMEM") }) return WorkFailure.NoMemory
    if (causes.any { it is SecurityException || it.mentions("EACCES") || it.mentions("EPERM") }) return WorkFailure.NoAccess
    if (causes.any { it is FileNotFoundException }) return WorkFailure.SourceMissing
    return WorkFailure.Unknown
}

private fun Throwable.mentions(word: String) = message?.contains(word) == true
