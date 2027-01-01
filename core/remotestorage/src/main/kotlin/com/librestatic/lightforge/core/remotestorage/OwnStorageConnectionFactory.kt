package com.librestatic.lightforge.core.remotestorage

import com.librestatic.lightforge.core.remotestorage.ftp.FtpRemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.sftp.SftpRemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.smb.SmbRemoteConnectionFactory
import com.librestatic.lightforge.core.remotestorage.webdav.WebDavRemoteConnectionFactory

class OwnStorageConnectionFactory : RemoteConnectionFactory {
    override fun connect(
        profile: RemoteProfile,
        credentials: RemoteCredentials,
        cancellation: RemoteCancellation,
    ): RemoteConnection {
        profile.validate()
        cancellation.check()
        RemoteTraffic.countBackup(profile.id, cancellation)
        return when (profile.protocol) {
            RemoteProtocol.SFTP ->
                SftpRemoteConnectionFactory().connect(profile, credentials, cancellation)
            RemoteProtocol.SMB ->
                SmbRemoteConnectionFactory().connect(profile, credentials, cancellation)
            RemoteProtocol.WEBDAV ->
                WebDavRemoteConnectionFactory().connect(profile, credentials, cancellation)
            RemoteProtocol.FTP ->
                FtpRemoteConnectionFactory().connect(profile, credentials, cancellation)
        }
    }
}
