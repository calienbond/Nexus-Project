package com.example.engine

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

data class MathResult(
    val input: String,
    val category: String,
    val output: String,
    val details: String = "",
    val isError: Boolean = false
)

/**
 * Pure-Kotlin deterministic offline math & physics engine.
 * Handles arithmetic, scientific functions, constants, quadratic roots (real & complex),
 * numerical derivatives/integrals, statistics, base conversions, Ohm's law, Lorentz gamma,
 * and common unit conversions — zero network, zero LLM hallucination.
 */
object OfflineMathEngine {

    private val constants = mapOf(
        "pi" to PI,
        "tau" to 2.0 * PI,
        "e" to Math.E,
        "phi" to (1.0 + sqrt(5.0)) / 2.0,
        "c" to 299_792_458.0,
        "h" to 6.62607015e-34,
        "g" to 9.80665,
        "G" to 6.67430e-11,
        "k" to 1.380649e-23
    )

    fun looksLikeMathQuery(raw: String): Boolean {
        val t = raw.trim()
        if (t.startsWith("@math", ignoreCase = true)) return true
        val lower = t.lowercase(Locale.US)
        if (lower.startsWith("solve ") || lower.startsWith("diff ") || lower.startsWith("integrate ") ||
            lower.startsWith("stats ") || lower.startsWith("base ") || lower.startsWith("lorentz ") ||
            lower.startsWith("ohm ") || lower.startsWith("convert ")
        ) return true
        // Pure expression heuristic: contains digits and math operators, no long prose
        val compact = t.replace(" ", "")
        return compact.length in 3..64 &&
            compact.any { it.isDigit() } &&
            compact.any { it in "+-*/^()" } &&
            Regex("^[0-9a-zA-Z_+\\-*/^().,%]+$").matches(compact) &&
            !t.contains('?') &&
            t.split(' ').size <= 6
    }

    fun evaluate(rawInput: String): MathResult {
        val cleaned = rawInput
            .replaceFirst(Regex("^@math\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
        if (cleaned.isBlank()) {
            return MathResult(rawInput, "Math", "Enter an expression or command (e.g. solve 1,-3,2 or lorentz 0.866).", isError = true)
        }

        val lower = cleaned.lowercase(Locale.US)
        return runCatching {
            when {
                lower.startsWith("solve ") -> solveQuadratic(cleaned, cleaned.substringAfter(' '))
                lower.startsWith("diff ") -> numericalDerivative(cleaned, cleaned.substringAfter(' '))
                lower.startsWith("integrate ") -> numericalIntegral(cleaned, cleaned.substringAfter(' '))
                lower.startsWith("stats ") -> computeStats(cleaned, cleaned.substringAfter(' '))
                lower.startsWith("base ") -> convertBase(cleaned, cleaned.substringAfter(' '))
                lower.startsWith("lorentz ") -> computeLorentz(cleaned, cleaned.substringAfter(' '))
                lower.startsWith("ohm ") -> computeOhm(cleaned, cleaned.substringAfter(' '))
                lower.startsWith("convert ") -> convertUnit(cleaned, cleaned.substringAfter(' '))
                else -> {
                    val value = ExprParser(cleaned).parse()
                    MathResult(
                        input = cleaned,
                        category = "Arithmetic / Scientific",
                        output = formatNumber(value),
                        details = "Exact local IEEE-754 evaluation"
                    )
                }
            }
        }.getOrElse { err ->
            MathResult(
                input = cleaned,
                category = "Math Error",
                output = err.message ?: "Could not parse expression",
                details = "Try: 2*(3+4)^2 | sin(pi/6) | solve 1,-3,2 | diff x^3 x=2 | integrate sin(x) 0..pi | stats 4,8,15,16,23,42 | lorentz 0.9 | ohm V=12 R=4",
                isError = true
            )
        }
    }

    private fun solveQuadratic(raw: String, arg: String): MathResult {
        val parts = arg.split(Regex("[,\\s]+")).filter { it.isNotBlank() }.map { ExprParser(it).parse() }
        require(parts.size == 3) { "Use: solve a, b, c (for ax² + bx + c = 0)" }
        val (a, b, c) = parts
        if (abs(a) < 1e-12) {
            require(abs(b) >= 1e-12) { "Not a valid equation (a and b are both 0)" }
            val x = -c / b
            return MathResult(raw, "Linear Solver", "x = ${formatNumber(x)}", "Degenerate linear case: bx + c = 0")
        }
        val disc = b * b - 4.0 * a * c
        val vertexX = -b / (2.0 * a)
        val vertexY = a * vertexX * vertexX + b * vertexX + c
        return if (disc >= 0.0) {
            val s = sqrt(disc)
            val x1 = (-b + s) / (2.0 * a)
            val x2 = (-b - s) / (2.0 * a)
            MathResult(
                raw, "Quadratic (Real)",
                "x₁ = ${formatNumber(x1)}, x₂ = ${formatNumber(x2)}",
                "Δ = ${formatNumber(disc)} · Vertex = (${formatNumber(vertexX)}, ${formatNumber(vertexY)})"
            )
        } else {
            val imag = sqrt(-disc) / (2.0 * a)
            MathResult(
                raw, "Quadratic (Complex)",
                "x = ${formatNumber(vertexX)} ± ${formatNumber(abs(imag))}i",
                "Δ = ${formatNumber(disc)} < 0 · Conjugate complex pair"
            )
        }
    }

    private fun numericalDerivative(raw: String, arg: String): MathResult {
        val match = Regex("(.+?)\\s+x\\s*=\\s*([^\\s]+)", RegexOption.IGNORE_CASE).find(arg.trim())
            ?: error("Use: diff <expr in x> x=<value> (e.g. diff x^3+2*x x=2)")
        val expr = match.groupValues[1].trim()
        val x0 = ExprParser(match.groupValues[2].trim()).parse()
        val h = 1e-6 * maxOf(1.0, abs(x0))
        val fPlus = ExprParser(expr, mapOf("x" to (x0 + h))).parse()
        val fMinus = ExprParser(expr, mapOf("x" to (x0 - h))).parse()
        val slope = (fPlus - fMinus) / (2.0 * h)
        return MathResult(
            raw, "Calculus · Derivative",
            "f'(${formatNumber(x0)}) ≈ ${formatNumber(slope)}",
            "Central difference on '$expr' (h = ${String.format(Locale.US, "%.2e", h)})"
        )
    }

    private fun numericalIntegral(raw: String, arg: String): MathResult {
        val match = Regex("(.+?)\\s+([^\\s]+)\\.\\.([^\\s]+)").find(arg.trim())
            ?: error("Use: integrate <expr in x> <a>..<b> (e.g. integrate sin(x) 0..pi)")
        val expr = match.groupValues[1].trim()
        val a = ExprParser(match.groupValues[2].trim()).parse()
        val b = ExprParser(match.groupValues[3].trim()).parse()
        val n = 200 // Even count for Simpson's rule
        val h = (b - a) / n
        var sum = ExprParser(expr, mapOf("x" to a)).parse() + ExprParser(expr, mapOf("x" to b)).parse()
        for (i in 1 until n) {
            val x = a + i * h
            val weight = if (i % 2 == 0) 2.0 else 4.0
            sum += weight * ExprParser(expr, mapOf("x" to x)).parse()
        }
        val integral = sum * (h / 3.0)
        return MathResult(
            raw, "Calculus · Integral",
            "∫ ≈ ${formatNumber(integral)}",
            "Composite Simpson's rule (n=$n) for '$expr' from ${formatNumber(a)} to ${formatNumber(b)}"
        )
    }

    private fun computeStats(raw: String, arg: String): MathResult {
        val vals = arg.split(Regex("[,\\s]+")).filter { it.isNotBlank() }.map { ExprParser(it).parse() }.sorted()
        require(vals.isNotEmpty()) { "Use: stats 1, 2, 3, 4" }
        val n = vals.size
        val sum = vals.sum()
        val mean = sum / n
        val median = if (n % 2 == 0) (vals[n / 2 - 1] + vals[n / 2]) / 2.0 else vals[n / 2]
        val variance = vals.sumOf { (it - mean).pow(2) } / n
        val std = sqrt(variance)
        return MathResult(
            raw, "Statistics",
            "mean=${formatNumber(mean)} · med=${formatNumber(median)} · σ=${formatNumber(std)}",
            "n=$n · sum=${formatNumber(sum)} · min=${formatNumber(vals.first())} · max=${formatNumber(vals.last())} · var=${formatNumber(variance)}"
        )
    }

    private fun convertBase(raw: String, arg: String): MathResult {
        val s = arg.trim().lowercase(Locale.US)
        val n = when {
            s.startsWith("0x") -> s.removePrefix("0x").toLong(16)
            s.startsWith("0b") -> s.removePrefix("0b").toLong(2)
            s.startsWith("0o") -> s.removePrefix("0o").toLong(8)
            else -> s.toLong(10)
        }
        return MathResult(
            raw, "Base Converter",
            "DEC=$n · HEX=0x${n.toString(16).uppercase(Locale.US)}",
            "BIN=0b${n.toString(2)} · OCT=0o${n.toString(8)}"
        )
    }

    private fun computeLorentz(raw: String, arg: String): MathResult {
        val cleaned = arg.trim().lowercase(Locale.US).removeSuffix("c")
        val beta = ExprParser(cleaned).parse()
        require(beta in 0.0..0.9999999) { "Use fraction of c in [0, 0.9999999], e.g. lorentz 0.866" }
        val gamma = 1.0 / sqrt(1.0 - beta * beta)
        val secPerHour = 3600.0 * gamma
        return MathResult(
            raw, "Relativity · Lorentz γ",
            "γ = ${formatNumber(gamma)} (${formatNumber(beta * 100.0)}% c)",
            "1.00h ship time = ${formatNumber(gamma)}h observer time (${formatNumber(secPerHour)}s)"
        )
    }

    private fun computeOhm(raw: String, arg: String): MathResult {
        val map = mutableMapOf<String, Double>()
        Regex("([VvIiRrPp])\\s*=\\s*([0-9.eE+\\-]+)").findAll(arg).forEach { m ->
            map[m.groupValues[1].uppercase(Locale.US)] = m.groupValues[2].toDouble()
        }
        var v = map["V"]
        var i = map["I"]
        var r = map["R"]
        var p = map["P"]
        when {
            v != null && r != null && r != 0.0 -> {
                i = v / r; p = v * i
            }
            v != null && i != null && i != 0.0 -> {
                r = v / i; p = v * i
            }
            i != null && r != null -> {
                v = i * r; p = v * i
            }
            p != null && v != null && v != 0.0 -> {
                i = p / v; r = v / i
            }
            p != null && i != null && i != 0.0 -> {
                v = p / i; r = v / i
            }
            p != null && r != null && r >= 0.0 -> {
                i = sqrt(p / r); v = i * r
            }
            else -> error("Provide any two of V, I, R, P (e.g. ohm V=12 R=4)")
        }
        return MathResult(
            raw, "Electronics · Ohm's Law",
            "V=${formatNumber(v)}V · I=${formatNumber(i)}A · R=${formatNumber(r)}Ω",
            "Power P = ${formatNumber(p)} W"
        )
    }

    private fun convertUnit(raw: String, arg: String): MathResult {
        val parts = arg.trim().split(Regex("\\s+")).filter { it.isNotBlank() && !it.equals("to", true) }
        require(parts.size >= 3) { "Use: convert <value> <from> <to> (e.g. convert 100 f c)" }
        val value = ExprParser(parts[0]).parse()
        val from = parts[1].lowercase(Locale.US)
        val to = parts[2].lowercase(Locale.US)
        val out = when (from to to) {
            "c" to "f" -> value * 9.0 / 5.0 + 32.0
            "f" to "c" -> (value - 32.0) * 5.0 / 9.0
            "c" to "k" -> value + 273.15
            "k" to "c" -> value - 273.15
            "km" to "mi" -> value * 0.62137119
            "mi" to "km" -> value / 0.62137119
            "m" to "ft" -> value * 3.2808399
            "ft" to "m" -> value / 3.2808399
            "kg" to "lb" -> value * 2.20462262
            "lb" to "kg" -> value / 2.20462262
            "gb" to "mb" -> value * 1024.0
            "mb" to "gb" -> value / 1024.0
            "hz" to "khz" -> value / 1000.0
            "khz" to "hz" -> value * 1000.0
            "hz" to "mhz" -> value / 1_000_000.0
            "w" to "kw" -> value / 1000.0
            "kw" to "w" -> value * 1000.0
            "v" to "mv" -> value * 1000.0
            "mv" to "v" -> value / 1000.0
            "deg" to "rad" -> value * PI / 180.0
            "rad" to "deg" -> value * 180.0 / PI
            else -> error("Unsupported pair '$from' -> '$to' (supports c/f/k, km/mi, m/ft, kg/lb, gb/mb, hz/khz/mhz, w/kw, v/mv, deg/rad)")
        }
        return MathResult(raw, "Unit Converter", "${formatNumber(out)} $to", "${formatNumber(value)} $from = ${formatNumber(out)} $to")
    }

    fun formatNumber(value: Double): String {
        if (value.isNaN()) return "NaN"
        if (value.isInfinite()) return if (value > 0) "∞" else "-∞"
        val rounded = round(value)
        return if (abs(value - rounded) < 1e-10 && abs(value) < 1e14) {
            rounded.roundToLong().toString()
        } else if (abs(value) >= 1e7 || (abs(value) > 0 && abs(value) < 1e-4)) {
            String.format(Locale.US, "%.5e", value)
        } else {
            String.format(Locale.US, "%.6f", value).trimEnd('0').trimEnd('.')
        }
    }

    /** Compact recursive-descent expression parser supporting variables, constants, functions, and factorial. */
    private class ExprParser(
        private val src: String,
        private val vars: Map<String, Double> = emptyMap()
    ) {
        private var pos = -1
        private var ch = 0

        fun parse(): Double {
            nextChar()
            val x = parseExpression()
            skipWhitespace()
            if (pos < src.length) error("Unexpected '${ch.toChar()}' near position $pos")
            return x
        }

        private fun nextChar() {
            ch = if (++pos < src.length) src[pos].code else -1
        }

        private fun skipWhitespace() {
            while (ch in listOf(' '.code, '\t'.code, '\n'.code, '\r'.code)) nextChar()
        }

        private fun eat(charToEat: Int): Boolean {
            skipWhitespace()
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }

        private fun parseExpression(): Double {
            var x = parseTerm()
            while (true) {
                x = when {
                    eat('+'.code) -> x + parseTerm()
                    eat('-'.code) -> x - parseTerm()
                    else -> return x
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parseFactor()
            while (true) {
                x = when {
                    eat('*'.code) -> x * parseFactor()
                    eat('/'.code) -> {
                        val d = parseFactor()
                        if (d == 0.0) error("Division by zero")
                        x / d
                    }
                    eat('%'.code) -> x % parseFactor()
                    else -> return x
                }
            }
        }

        private fun parseFactor(): Double {
            if (eat('+'.code)) return parseFactor()
            if (eat('-'.code)) return -parseFactor()
            var x: Double
            skipWhitespace()
            val startPos = pos
            when {
                eat('('.code) -> {
                    x = parseExpression()
                    require(eat(')'.code)) { "Missing closing parenthesis" }
                }
                (ch in '0'.code..'9'.code) || ch == '.'.code -> {
                    while ((ch in '0'.code..'9'.code) || ch == '.'.code) nextChar()
                    // Scientific notation like 1e-5
                    if (ch == 'e'.code || ch == 'E'.code) {
                        val savePos = pos
                        val saveCh = ch
                        nextChar()
                        if (ch == '+'.code || ch == '-'.code) nextChar()
                        if (ch in '0'.code..'9'.code) {
                            while (ch in '0'.code..'9'.code) nextChar()
                        } else {
                            pos = savePos; ch = saveCh
                        }
                    }
                    x = src.substring(startPos, pos).toDouble()
                }
                ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code -> {
                    while (ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code || ch in '0'.code..'9'.code) nextChar()
                    val name = src.substring(startPos, pos)
                    val lower = name.lowercase(Locale.US)
                    skipWhitespace()
                    if (ch == '('.code) {
                        eat('('.code)
                        val args = mutableListOf<Double>()
                        if (!eat(')'.code)) {
                            do {
                                args.add(parseExpression())
                            } while (eat(','.code))
                            require(eat(')'.code)) { "Missing ')' for function $name" }
                        }
                        x = evalFunction(lower, args)
                    } else {
                        x = vars[lower] ?: vars[name] ?: constants[name] ?: constants[lower]
                            ?: error("Unknown symbol '$name'")
                    }
                }
                else -> error("Unexpected character '${if (ch == -1) "EOF" else ch.toChar().toString()}'")
            }
            if (eat('!'.code)) {
                val n = x.roundToLong()
                require(n in 0..170) { "Factorial out of range (0..170)" }
                var f = 1.0
                for (i in 2..n) f *= i.toDouble()
                x = f
            }
            if (eat('^'.code)) x = x.pow(parseFactor())
            return x
        }

        private fun evalFunction(fn: String, args: List<Double>): Double {
            require(args.isNotEmpty()) { "Function '$fn' needs at least 1 argument" }
            val a = args[0]
            return when (fn) {
                "sin" -> sin(a)
                "cos" -> cos(a)
                "tan" -> tan(a)
                "asin" -> asin(a)
                "acos" -> acos(a)
                "atan" -> atan(a)
                "sinh" -> sinh(a)
                "cosh" -> cosh(a)
                "tanh" -> tanh(a)
                "sqrt" -> sqrt(a)
                "cbrt" -> a.pow(1.0 / 3.0)
                "abs" -> abs(a)
                "ln" -> ln(a)
                "log", "log10" -> log10(a)
                "log2" -> log2(a)
                "exp" -> exp(a)
                "floor" -> floor(a)
                "ceil" -> ceil(a)
                "round" -> round(a)
                "min" -> args.minOrNull() ?: a
                "max" -> args.maxOrNull() ?: a
                "pow" -> {
                    require(args.size >= 2) { "pow(base, exp) needs 2 args" }
                    a.pow(args[1])
                }
                else -> error("Unknown function '$fn'")
            }
        }
    }
}
