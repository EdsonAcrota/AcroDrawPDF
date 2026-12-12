package com.acrodraw.pdf.data.cloud

/**
 * Direcciones públicas del proyecto Neon (misty-field-97983273). No son secretos:
 * la seguridad está en la contraseña de cada usuario y en el JWT que entrega Better Auth.
 */
object CloudConfig {
    /** Managed Better Auth del proyecto. */
    const val AUTH_URL = "https://ep-steep-morning-aw4ay0tb.neonauth.c-12.us-east-1.aws.neon.tech/neondb/auth"

    /**
     * URL de la función `api` desplegada en Neon. Se puede cambiar en la pantalla Cuenta y nube
     * (queda guardada en el teléfono).
     */
    const val DEFAULT_API_URL = "https://br-green-mouse-awhxmexx-api.compute.c-12.us-east-1.aws.neon.tech"

    /** Neon Auth confía por defecto en https://localhost: es el origen que usan las apps nativas. */
    const val NATIVE_ORIGIN = "https://localhost"
}
