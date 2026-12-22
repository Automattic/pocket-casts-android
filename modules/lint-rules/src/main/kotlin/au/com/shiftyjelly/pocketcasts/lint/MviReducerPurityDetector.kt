package au.com.shiftyjelly.pocketcasts.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import org.jetbrains.kotlin.psi.KtProperty
import org.jetbrains.uast.UAnonymousClass
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UElement
import org.jetbrains.uast.UField
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.skipParenthesizedExprDown

/**
 * Keeps MVI reducers pure: a reducer computes the new state and effects from the current state and the action, and
 * nothing else. Reducers are separate objects rather than a `reduce()` method on the ViewModel. `MviReducer` is a
 * plain interface, so a lambda or function reference reducer does not compile. This detector reports a reducer that:
 *
 * - is given dependencies through its constructor;
 * - is an anonymous object, which can capture the ViewModel's dependencies;
 * - is the ViewModel itself;
 * - keeps state between calls in a `var`, or in a property initialized directly with a mutable collection, flow or
 *   atomic.
 *
 * It does not catch everything: calls to global objects (such as `FeatureFlag` or the system clock) and mutable state
 * behind a delegate (such as `by lazy { mutableListOf() }`) are left to code review.
 */
class MviReducerPurityDetector :
    Detector(),
    SourceCodeScanner {

    override fun applicableSuperClasses(): List<String> = listOf(MVI_REDUCER)

    override fun visitClass(context: JavaContext, declaration: UClass) {
        if (declaration.isInterface) return

        if (context.evaluator.inheritsFrom(declaration.javaPsi, MVI_VIEW_MODEL, false)) {
            context.report(
                DEPENDENCIES,
                declaration,
                context.getNameLocation(declaration),
                "This ViewModel is its own reducer, so `reduce` can reach its dependencies. " +
                    "Move the reducer to a separate `object` that implements `MviReducer`.",
            )
            return
        }

        if (declaration is UAnonymousClass) {
            context.report(
                DEPENDENCIES,
                declaration,
                context.getLocation(declaration as UElement),
                "An anonymous reducer can capture dependencies from the enclosing scope. " +
                    "Declare it as a named `object` that implements `MviReducer`.",
            )
            return
        }

        declaration.methods
            .filter { method -> method.isConstructor && method.uastParameters.isNotEmpty() }
            // @JvmOverloads gives one source constructor several JVM constructors: report it once.
            .distinctBy { constructor -> constructor.sourcePsi }
            .forEach { constructor ->
                context.report(
                    DEPENDENCIES,
                    constructor,
                    context.getLocation(constructor as UElement),
                    "A reducer must not take constructor parameters. Return an `MviEffect` and run it in " +
                        "`handleInternalEffect`, or pass the value in through the state or the action.",
                )
            }

        declaration.fields.forEach { field ->
            val property = field.sourcePsi as? KtProperty ?: return@forEach
            val message = when {
                property.isVar -> "A reducer must not keep state in a `var`. Keep it in the screen state."
                field.hasMutableInitializer() -> "A reducer must not keep state in a mutable collection, flow or atomic. Keep it in the screen state."
                else -> null
            }
            if (message != null) {
                context.report(MUTABLE_STATE, field, context.getLocation(field as UElement), message)
            }
        }
    }

    private fun UField.hasMutableInitializer(): Boolean {
        var initializer = uastInitializer?.skipParenthesizedExprDown() ?: return false
        if (initializer is UQualifiedReferenceExpression) initializer = initializer.selector
        val call = initializer as? UCallExpression ?: return false
        return call.methodName in MUTABLE_FACTORIES || call.classReference?.resolvedName in MUTABLE_FACTORIES
    }

    companion object {
        private const val MVI_PACKAGE = "au.com.shiftyjelly.pocketcasts.mvi"
        private const val MVI_REDUCER = "$MVI_PACKAGE.MviReducer"
        private const val MVI_VIEW_MODEL = "$MVI_PACKAGE.MviViewModel"

        private val MUTABLE_FACTORIES = setOf(
            "mutableListOf",
            "mutableSetOf",
            "mutableMapOf",
            "arrayListOf",
            "hashSetOf",
            "hashMapOf",
            "linkedSetOf",
            "linkedMapOf",
            "ArrayList",
            "HashSet",
            "HashMap",
            "LinkedHashSet",
            "LinkedHashMap",
            "ConcurrentHashMap",
            "MutableStateFlow",
            "MutableSharedFlow",
            "Channel",
            "mutableStateOf",
            "AtomicBoolean",
            "AtomicInteger",
            "AtomicLong",
            "AtomicReference",
        )

        private val IMPLEMENTATION = Implementation(MviReducerPurityDetector::class.java, Scope.JAVA_FILE_SCOPE)

        @JvmField
        val DEPENDENCIES: Issue = Issue.create(
            id = "MviReducerDependencies",
            briefDescription = "MVI reducer can reach dependencies",
            explanation = """
                An `MviReducer` must be a pure function of the current state and the action. Declare it as a \
                named `object` that implements `MviReducer`. Constructor parameters, anonymous objects and a ViewModel \
                that is its own reducer can all reach repositories, settings or analytics. Return an `MviEffect` instead and run it in `handleInternalEffect`, or pass the value in \
                through the state or the action.
            """,
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.ERROR,
            implementation = IMPLEMENTATION,
        )

        @JvmField
        val MUTABLE_STATE: Issue = Issue.create(
            id = "MviReducerMutableState",
            briefDescription = "MVI reducer keeps mutable state",
            explanation = """
                An `MviReducer` must not keep state between calls: no `var` properties and no mutable \
                collections, flows or atomics. Everything the screen needs to remember belongs in its state, so \
                the same state and action always produce the same result.
            """,
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.ERROR,
            implementation = IMPLEMENTATION,
        )
    }
}
