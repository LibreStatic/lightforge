package com.librestatic.lightforge

/** What the person is told when a change to one file, such as a rename, did not happen. */
internal fun writeFailureMessage(failure: Throwable): Int =
    if (failure is java.nio.file.FileAlreadyExistsException) R.string.rename_name_taken else R.string.media_change_failed
