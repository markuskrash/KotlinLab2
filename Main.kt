import kotlin.reflect.KClass
import kotlin.reflect.KParameter
import kotlin.reflect.KType
import kotlin.reflect.full.primaryConstructor
import kotlin.reflect.full.createType


fun serialize(obj: Any?): String {
    val flat = mutableMapOf<String, Any?>()

    fun walk(prefix: String?, value: Any?) {
        when (value) {
            null -> flat[prefix ?: ""] = null
            is String, is Number, is Boolean -> flat[prefix ?: ""] = value
            is List<*> -> flat[prefix ?: ""] = value.map { it }
            else -> {
                val kclass = value::class
                val props = kclass.members.filter { it.parameters.size == 1 }
                for (prop in props) {
                    val name = prop.name
                    val propValue = prop.call(value)
                    val key = if (prefix == null || prefix.isEmpty()) name else "$prefix.$name"
                    when (propValue) {
                        null, is String, is Number, is Boolean, is List<*> -> walk(key, propValue)
                        else -> walk(key, propValue)
                    }
                }
            }
        }
    }

    walk(null, obj)

    fun fmtValue(v: Any?): String = when (v) {
        null -> ""
        is String -> "\"${v.replace("\\", "\\\\").replace("\"", "\\\"") }\""
        is Boolean -> v.toString()
        is Int, is Long, is Double, is Float -> v.toString()
        is List<*> -> v.joinToString(prefix = "[", postfix = "]") { elem -> fmtValue(elem) }
        else -> throw IllegalArgumentException("Unsupported value type: ${v::class}")
    }

    val sb = StringBuilder()
    for ((k, v) in flat.toSortedMap()) {
        sb.append(k)
        sb.append(" = ")
        sb.append(fmtValue(v))
        sb.append("\n")
    }
    return sb.toString()
}

fun parseTomlToMap(toml: String): Map<String, Any?> {
    val result = mutableMapOf<String, Any?>()

    val lines = toml.lines()
    val keyValRegex = Regex("^\\s*([A-Za-z0-9_.-]+)\\s*=\\s*(.+)\\s*$")

    for (raw in lines) {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("#")) continue
        val m = keyValRegex.matchEntire(line) ?: continue
        val rawKey = m.groupValues[1]
        var rawVal = m.groupValues[2]

        if (rawVal.contains("#")) {
            if (!rawVal.trimStart().startsWith("\"")) rawVal = rawVal.substringBefore("#").trim()
        }

        val parsedVal: Any? = when {
            rawVal.startsWith("\"") && rawVal.endsWith("\"") -> rawVal.drop(1).dropLast(1).replace("\\\"", "\"").replace("\\\\", "\\")
            rawVal.equals("true", ignoreCase = true) -> true
            rawVal.equals("false", ignoreCase = true) -> false
            rawVal.startsWith("[") && rawVal.endsWith("]") -> {
                val inside = rawVal.drop(1).dropLast(1)
                val items = mutableListOf<String>()
                val cur = StringBuilder()
                var inQuotes = false
                for (ch in inside) {
                    when (ch) {
                        '"' -> { cur.append(ch); inQuotes = !inQuotes }
                        ',' -> if (inQuotes) cur.append(ch) else { items.add(cur.toString().trim()); cur.clear() }
                        else -> cur.append(ch)
                    }
                }
                if (cur.isNotEmpty()) items.add(cur.toString().trim())
                items.map { it ->
                    val t = it
                    when {
                        t.startsWith("\"") && t.endsWith("\"") -> t.drop(1).dropLast(1)
                        t.equals("true", ignoreCase = true) -> true
                        t.equals("false", ignoreCase = true) -> false
                        t.contains(".") -> t.toDoubleOrNull() ?: t
                        else -> t.toLongOrNull() ?: t
                    }
                }
            }
            rawVal.contains('.') -> rawVal.toDoubleOrNull() ?: rawVal
            else -> rawVal.toLongOrNull() ?: rawVal
        }

        val parts = rawKey.split('.')
        var curMap: MutableMap<String, Any?> = result
        for (i in 0 until parts.size - 1) {
            val p = parts[i]
            if (curMap[p] !is MutableMap<*, *>) curMap[p] = mutableMapOf<String, Any?>()
            curMap = curMap[p] as MutableMap<String, Any?>
        }
        curMap[parts.last()] = parsedVal
    }

    return result
}

fun constructFromMap(clazz: KClass<*>, map: Map<String, Any?>): Any {
    val ctor = clazz.primaryConstructor ?: throw IllegalArgumentException("No primary constructor for ${clazz}")
    val args = mutableMapOf<KParameter, Any?>()

    for (param in ctor.parameters) {
        val name = param.name ?: continue
        if (!map.containsKey(name)) continue
        val raw = map[name]
        val converted = convertValue(raw, param.type)
        args[param] = converted
    }

    return ctor.callBy(args)
}

fun convertValue(raw: Any?, targetType: KType): Any? {
    if (raw == null) return null
    val classifier = targetType.classifier

    val isNullable = targetType.isMarkedNullable

    when (classifier) {
        Int::class, java.lang.Integer::class -> return when (raw) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            else -> null
        }
        Long::class, java.lang.Long::class -> return when (raw) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull()
            else -> null
        }
        Double::class -> return when (raw) {
            is Number -> raw.toDouble()
            is String -> raw.toDoubleOrNull()
            else -> null
        }
        Float::class -> return when (raw) {
            is Number -> raw.toFloat()
            is String -> raw.toFloatOrNull()
            else -> null
        }
        String::class -> return raw.toString()
        Boolean::class -> return when (raw) {
            is Boolean -> raw
            is String -> raw.equals("true", ignoreCase = true)
            else -> null
        }
    }

    if (classifier == List::class || classifier == MutableList::class) {
        if (raw !is List<*>) return null
        val elemKType = targetType.arguments.firstOrNull()?.type
        if (elemKType == null) return raw
        return raw.map { elem -> convertValue(elem, elemKType) }
    }

    if (classifier is KClass<*>) {
        val kcls = classifier
        if (raw is Map<*, *>) {
            val m = raw.mapKeys { it.key as String }
            return constructFromMap(kcls, m as Map<String, Any?>)
        }
    }

    return raw
}

inline fun <reified T : Any> deserialize(toml: String): T {
    val nested = parseTomlToMap(toml)
    val obj = constructFromMap(T::class, nested)
    @Suppress("UNCHECKED_CAST")
    return obj as T
}

data class Address(val city: String, val zip: Int)

data class Person(
    val name: String,
    val age: Int,
    val email: String?,
    val tags: List<String>,
    val address: Address
)

fun main() {
    val person = Person(
        name = "Ivan",
        age = 30,
        email = "ivan@example.com",
        tags = listOf("kotlin", "toml", "dev"),
        address = Address(city = "Moscow", zip = 101000)
    )

    val toml = serialize(person)
    println("Serialized TOML:\n$toml")

    val newPerson : Person = deserialize(toml)
    println("Deserialized object: $newPerson")
}
