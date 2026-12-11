package app.lumiere.core.rules

private const val HOUR = 60

/** [minutes] as a person says them: "45m", "2h", "2h 46m". */
fun runtimeText(minutes: Int): String {
    val hours = minutes / HOUR
    val rest = minutes % HOUR
    return listOfNotNull("${hours}h".takeIf { hours > 0 }, "${rest}m".takeIf { rest > 0 }).joinToString(" ")
}
