package com.yonsound.engine.cipher

import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Function
import org.mozilla.javascript.RhinoException
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined

/** Mesin JS yang dipakai [YonsoundPlayerCipher]. Dipisah supaya bisa diganti (mis. QuickJS) dan diuji. */
internal interface JsRuntime {
    /** Mengevaluasi [script] sekali; hasilnya bisa dipanggil berkali-kali lewat [JsModule.call]. */
    fun load(script: String): JsModule
}

internal interface JsModule {
    /** Memanggil fungsi global [function] dengan satu argumen string dan mengembalikan hasilnya sebagai string. */
    fun call(function: String, argument: String): String
}

internal class JsRuntimeException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Rhino dalam mode interpreter (wajib di Android: tanpa pembuatan bytecode) dengan scope "safe":
 * tidak ada akses ke kelas Java/`Packages`, sehingga JS dari player script tidak bisa menyentuh sistem.
 * Tiap eksekusi dibatasi waktu agar fungsi yang macet tidak menggantung thread pemutaran.
 *
 * Dependency: `org.mozilla:rhino:1.8.1` (MPL-2.0, kompatibel Android, teruji di `YonsoundCipherTest`).
 */
internal object RhinoJsRuntime : JsRuntime {
    private const val CALL_TIMEOUT_MS = 4_000L
    private const val INSTRUCTION_STEP = 20_000

    private class DeadlineExceeded : Error("JS execution time limit exceeded")

    private val deadline = ThreadLocal<Long>()

    private val factory = object : ContextFactory() {
        override fun makeContext(): Context {
            val cx = super.makeContext()
            cx.optimizationLevel = -1
            cx.languageVersion = Context.VERSION_ES6
            cx.instructionObserverThreshold = INSTRUCTION_STEP
            return cx
        }

        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            val limit = deadline.get() ?: return
            if (System.nanoTime() > limit) throw DeadlineExceeded()
        }
    }

    override fun load(script: String): JsModule {
        val cx = factory.enterContext()
        try {
            deadline.set(System.nanoTime() + CALL_TIMEOUT_MS * 1_000_000)
            val scope = cx.initSafeStandardObjects()
            cx.evaluateString(scope, script, "player-snippet", 1, null)
            return RhinoModule(scope)
        } catch (e: RhinoException) {
            throw JsRuntimeException("JS load failed: ${e.message}", e)
        } catch (e: DeadlineExceeded) {
            throw JsRuntimeException("JS load timed out", e)
        } finally {
            deadline.remove()
            Context.exit()
        }
    }

    private class RhinoModule(private val scope: Scriptable) : JsModule {
        @Synchronized
        override fun call(function: String, argument: String): String {
            val cx = factory.enterContext()
            try {
                deadline.set(System.nanoTime() + CALL_TIMEOUT_MS * 1_000_000)
                val fn = ScriptableObject.getProperty(scope, function) as? Function
                    ?: throw JsRuntimeException("JS function '$function' is not defined")
                val result = fn.call(cx, scope, scope, arrayOf<Any>(argument))
                if (result == null || result === Undefined.instance) {
                    throw JsRuntimeException("JS function '$function' returned no value")
                }
                return Context.toString(result)
            } catch (e: RhinoException) {
                throw JsRuntimeException("JS call failed: ${e.message}", e)
            } catch (e: DeadlineExceeded) {
                throw JsRuntimeException("JS call timed out", e)
            } finally {
                deadline.remove()
                Context.exit()
            }
        }
    }
}
