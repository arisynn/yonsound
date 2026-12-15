package com.yonsound.engine.catalog

import com.yonsound.engine.core.YonsoundDiagnostics
import kotlinx.coroutines.CancellationException

/**
 * Pembungkus parsing per-item katalog (F8, Fase 2).
 *
 * Bila satu item JSON memiliki struktur baru/rusak, hanya item tersebut yang di-skip dan dicatat
 * melalui [YonsoundDiagnostics.recordParserDrop] tanpa menjatuhkan seluruh shelf atau hasil pencarian.
 */
internal inline fun <T> parseCatalogItem(block: () -> T?): T? = try {
    block()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: Throwable) {
    YonsoundDiagnostics.recordParserDrop()
    null
}
