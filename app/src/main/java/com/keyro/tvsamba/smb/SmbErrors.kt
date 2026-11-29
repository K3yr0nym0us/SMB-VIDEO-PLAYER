package com.keyro.tvsamba.smb

import com.hierynomus.mserref.NtStatus
import com.hierynomus.mssmb2.SMBApiException

/**
 * True si el error SMB indica que el archivo o alguna carpeta de la ruta
 * ya no existen en el servidor.
 */
fun Throwable.isSmbPathMissing(): Boolean =
    generateSequence(this) { it.cause }.any { cause ->
        cause is SMBApiException &&
            (
                cause.status == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND ||
                    cause.status == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND
            )
    }
