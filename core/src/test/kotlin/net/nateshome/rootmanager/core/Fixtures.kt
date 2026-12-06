package net.nateshome.rootmanager.core

object Fixtures {
    fun text(name: String): String =
        Fixtures::class.java.classLoader!!.getResourceAsStream("fixtures/$name")
            ?.use { it.readBytes().decodeToString() }
            ?: error("missing fixture $name")
}
