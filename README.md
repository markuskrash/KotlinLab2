1. Цель задачи:

Сделать простой, понятный и расширяемый TOML-сериализатор и десериализатор для Kotlin data class-ов, чтобы можно было
писать:

`val person = Person(…)
val toml = serialize(person)
val newPerson = deserialize<Person>(toml)`

2. Что было реализовано:

-   `serialize(obj: Any?): String`

Делает сериализацию: рекурсивно проходит объект, собирает ключи и значения
Поддерживаются: String, числа (Int/Long/Double/Float), Boolean, List<*> (из которых элементы форматируются рекурсивно), null
Экранирует кавычки и обратные слэши в строках
Выдаёт всегда одинаквый вывод (ключи сортируются)

-  ` parseTomlToMap(toml: String): Map<String, Any?>`

Простой парсер ключ = значение, игнорирующий комментарии и обрезающий комментарии после значения 
Поддерживает строки в кавычках, true/false, числа (long/double) и простые массивы в синтаксисе [a, b, c]
Разворачивает ключи в вложенные Map-ы: `address.city = "M" → mapOf("address" to mapOf("city" to "M"))`

-   `constructFromMap(clazz: KClass<*>, map: Map<String, Any?>): Any`

Через Kotlin reflection (primaryConstructor и параметры конструктора) сопоставляет значения из Map с параметрами конструктора и вызывает ctor.callBy(args)
Для приведения типов используется вспомогательная функция convertValue

-   `convertValue(raw: Any?, targetType: KType): Any?`

Приводит raw к желаемому KType: Int/Long/Double/Float/String/Boolean
Рекурсивно обрабатывает List<T> и вложенные data class-ы

-   `inline fun <reified T : Any> deserialize(toml: String): T`

позволяет писать `val newPerson : Person = deserialize(toml)`, а не val `newPerson = deserialize<Person>(toml)`

3. Что не получилось:

-   Не реализована полная спецификация TOML

-   Типы:

enum-е и сложные типы не поддержаны
Map как поле (например Map<String, Int>) — не поддерживается напрямую

-   Null-обработка:

сериализация null выводится как пустое значение справа от = — это простое решение, но не всегда желательное; нужно явное представление null в TOML

-   Проверка отсутствующих обязательных полей:

если в TOML нет обязательного параметра конструктора без значения по умолчанию, ctor.callBy выдаст ошибку 