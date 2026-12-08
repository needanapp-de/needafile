package de.needanapp.needafile.remote

/**
 * How copies to and from servers are tuned. Fixed in normal use; only the measuring tool of debug builds changes them,
 * to compare with the way it was before. Read when a connection opens, so a change applies to the next one.
 *
 * Measured 2026-12 on a OnePlus 7 Pro in Wi-Fi 5 (plain TCP 33 MB/s), against Samba with SMB 3.1.1 encryption and
 * OpenSSH: SMB went from 9 MB/s down and 8 up to 33–35 both ways, SFTP from 18 to 33–35. Android's crypto alone
 * brought SMB to 24, several blocks at once the rest; SFTP needed 32 requests at once besides AES-GCM.
 */
internal object TransferTuning {
    /**
     * SMB 3 encryption and signing by Android's own crypto, which uses the processor's AES instructions, instead of
     * BouncyCastle in plain Java (SMBJ's choice on Android).
     */
    @Volatile
    var smbPlatformCrypto = true

    /**
     * The most an SMB read or write asks for at once; the server may allow less. SMBJ's own default is 1 MiB; 512 KiB
     * four at a time reached the network's speed as well and keeps slow links within the timeout.
     */
    @Volatile
    var smbBlockSize = 512 * 1024

    /** How many SMB reads or writes are on their way at once; 1 is SMBJ's own streams, one after the other. */
    @Volatile
    var smbInFlight = 4

    /** SFTP prefers AES-GCM by Android's own crypto over sshj's ChaCha20 in plain Java. */
    @Volatile
    var sftpPlatformCiphers = true

    /** How many SFTP reads or writes (32 KiB each) are on their way at once; 16 held downloads at 26 MB/s. */
    @Volatile
    var sftpInFlight = 32

    /**
     * How many small files a copy to or from a server works on at once, each on a connection of its own. Every file
     * costs a few round trips to open, finish and close it: one after the other, 4 KB files went at 80 a second, eight
     * at once at 500 (four: 350), 100 KB files at 50 and 185 a second. Large files still go one after the other.
     */
    @Volatile
    var parallelFiles = 8
}
