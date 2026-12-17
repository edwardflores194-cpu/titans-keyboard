package com.titanskeyboard.keyboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileNotFoundException

/**
 * v0.2.9 · Entrega un GIF guardado a la app del chat cuando el usuario lo toca en el teclado. No es público
 * (exported=false): solo la app del campo recibe un permiso de lectura temporal para ese archivo, que
 * Android le da con commitContent. Solo lectura, solo nombres generados por la app y solo dentro de la
 * carpeta privada. Se declara en el manifiesto de Titans Keyboard (keyboard-app), con la autoridad
 * «<paquete>.misgifs».
 */
class ProveedorGifs : ContentProvider() {
    private val almacen by lazy { AlmacenGifs.de(requireNotNull(context)) }

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = nombreDe(uri)?.let { ReglasGifs.tipoDeNombre(it)?.mime }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (!ReglasGifs.modoPermitido(mode)) throw SecurityException("Solo lectura")
        val archivo = almacen.archivo(nombreDe(uri)) ?: throw FileNotFoundException("No existe")
        return ParcelFileDescriptor.open(archivo, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        val nombre = nombreDe(uri) ?: return null
        val archivo = almacen.archivo(nombre) ?: return null
        val tipo = ReglasGifs.tipoDeNombre(nombre) ?: return null
        val columnas = projection?.filter { it == OpenableColumns.DISPLAY_NAME || it == OpenableColumns.SIZE }
            ?.toTypedArray()?.takeIf { it.isNotEmpty() } ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(columnas, 1).apply {
            // Nombre visible genérico: nunca el nombre original del archivo.
            addRow(columnas.map { if (it == OpenableColumns.SIZE) archivo.length() else "gif.${tipo.extension}" })
        }
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private fun nombreDe(uri: Uri): String? {
        return ReglasGifs.nombreDeRuta(uri.authority, autoridad(requireNotNull(context)), uri.pathSegments.orEmpty())
    }

    companion object {
        fun autoridad(contexto: Context) = "${contexto.packageName}.misgifs"
        fun uri(contexto: Context, nombre: String): Uri =
            Uri.Builder().scheme("content").authority(autoridad(contexto)).appendPath("g").appendPath(nombre).build()
        /** ¿Esta app trae «Mis GIFs»? (Titans Keyboard sí; un anfitrión sin el proveedor, no.) */
        fun disponible(contexto: Context): Boolean =
            contexto.packageManager.resolveContentProvider(autoridad(contexto), 0) != null
    }
}
