package com.librestatic.lightforge.core.remotestorage.browse

import com.librestatic.lightforge.core.remotestorage.RemoteCancellation
import com.librestatic.lightforge.core.remotestorage.RemoteCredentials
import com.librestatic.lightforge.core.remotestorage.RemoteProfile
import com.librestatic.lightforge.core.remotestorage.RemoteProtocol
import com.librestatic.lightforge.core.remotestorage.RemoteTraffic
import com.librestatic.lightforge.core.remotestorage.ftp.FtpRemoteBrowserFactory
import com.librestatic.lightforge.core.remotestorage.sftp.SftpRemoteBrowser
import com.librestatic.lightforge.core.remotestorage.sftp.SftpRemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.smb.SmbRemoteBrowser
import com.librestatic.lightforge.core.remotestorage.smb.SmbRemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.webdav.WebDavClient
import com.librestatic.lightforge.core.remotestorage.webdav.WebDavRemoteBrowser

class OwnStorageBrowserFactory : RemoteBrowserFactory {
    override fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteBrowser =
        credentials.use {
            profile.validate()
            cancellation.check()
            // Only the albums count by themselves. The rest is to set up or look at backups.
            if (cancellation.traffic == null) RemoteTraffic.countBackup(profile.id, cancellation)
            when (profile.protocol) {
                RemoteProtocol.SFTP ->
                    SftpRemoteConnectionFactory().session(profile, credentials, cancellation) { ssh, sftp, sockets, _ ->
                        SftpRemoteBrowser(ssh, sftp, sockets, cancellation, "${profile.username}@${profile.host}:${profile.port}")
                    }
                RemoteProtocol.SMB ->
                    SmbRemoteConnectionFactory().session(profile, credentials, cancellation) { client, sockets, share, _ ->
                        SmbRemoteBrowser(client, sockets, share, cancellation)
                    }
                RemoteProtocol.WEBDAV -> {
                    val client = WebDavClient(profile, credentials, cancellation)
                    try {
                        // HTTP only speaks when spoken to: this is what finds a wrong password or address.
                        client.stat(RemotePath.parse(profile.root))
                            ?: throw com.librestatic.lightforge.core.remotestorage.RemoteStorageException(
                                com.librestatic.lightforge.core.remotestorage.RemoteFailure.NOT_FOUND,
                            )
                        WebDavRemoteBrowser(client)
                    } catch (error: Exception) {
                        client.close()
                        throw error
                    }
                }
                RemoteProtocol.FTP -> FtpRemoteBrowserFactory().connect(profile, credentials, cancellation)
            }
        }
}
