package com.librestatic.lightforge.feature.remotealbums

import com.librestatic.lightforge.core.remotestorage.RemoteFailure
import com.librestatic.lightforge.core.remotestorage.RemoteStorageException

/** The server does not let anybody in like this: it is not asked again until the person changes something. */
internal val RefusedByServer = setOf(RemoteFailure.AUTHENTICATION, RemoteFailure.IDENTITY_REQUIRED, RemoteFailure.IDENTITY_CHANGED)

/** The connection failed, and not something that the server answered about one file or folder. */
internal val RemoteStorageException.isLost: Boolean
    get() = failure == RemoteFailure.CONNECTION && !answered
