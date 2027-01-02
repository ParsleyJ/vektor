package knotary.buildlogic.detekt

import dev.detekt.api.Config
import dev.detekt.api.RuleSetProvider
import dev.detekt.api.valueOrNull
import dev.detekt.core.config.CompositeConfig
import dev.detekt.core.config.YamlConfig
import java.io.File
import java.util.ServiceLoader

/**
 * K-18: writes the rules that Detekt runs under `--build-upon-default-config`, Detekt's own settings below those in
 * `args[0]`, to `args[1]` (see [DetektRuleIds.lines]). A rule's limits are the numbers in its settings. It runs in
 * Detekt's own process, with Detekt's classes, as the `detektRules` task.
 */
fun main(args: Array<String>) {
    val ours = File(args[0]).reader().use { YamlConfig.load(reader = it) }
    val defaults =
        checkNotNull(value = CompositeConfig::class.java.getResource("/default-detekt-config.yml")) {
            "Detekt's default settings are missing"
        }.openStream().reader().use { YamlConfig.load(reader = it) }
    val active =
        ServiceLoader.load(RuleSetProvider::class.java).flatMap { provider ->
            activeIn(provider = provider, ours = ours, defaults = defaults)
        }
    val list = File(args[1]).apply { parentFile.mkdirs() }
    list.writeText(text = DetektRuleIds.lines(active = active).joinToString(separator = "\n", postfix = "\n"))
}

private fun activeIn(
    provider: RuleSetProvider,
    ours: YamlConfig,
    defaults: YamlConfig,
): List<ActiveRule> {
    val set = provider.ruleSetId.value
    val settings = CompositeConfig(lookFirst = ours.subConfig(key = set), lookSecond = defaults.subConfig(key = set))
    if (settings.valueOrNull<Boolean>(key = "active") == false) {
        return emptyList()
    }
    val names =
        provider
            .instance()
            .rules.keys
            .map { it.value }
            .toSet()
    return settings
        .subConfigKeys()
        .filter { it.substringBefore(delimiter = '/') in names }
        .filter { settings.subConfig(key = it).valueOrNull<Boolean>(key = "active") == true }
        .map { rule ->
            val keys =
                ours
                    .subConfig(key = set)
                    .subConfig(key = rule)
                    .properties.keys +
                    defaults
                        .subConfig(key = set)
                        .subConfig(key = rule)
                        .properties.keys
            ActiveRule(
                set = set,
                rule = rule,
                limits = limitsOf(settings = settings.subConfig(key = rule), keys = keys),
                named = namedIn(settings = settings.subConfig(key = rule), keys = keys),
            )
        }
}

private fun limitsOf(
    settings: Config,
    keys: Set<String>,
): List<String> =
    keys.sorted().mapNotNull { key ->
        when (val value = settings.valueOrNull<Any>(key = key)) {
            is Number -> "$key=$value"
            else -> null
        }
    }

/** The rule IDs that the reasons in a rule's lists name, such as `ForbiddenMethodCall`'s `methods`. */
private fun namedIn(
    settings: Config,
    keys: Set<String>,
): List<String> =
    keys.flatMap { key ->
        when (val value = settings.valueOrNull<Any>(key = key)) {
            is List<*> ->
                DetektRuleIds.NAMED_ID
                    .findAll(input = value.toString())
                    .map { it.groupValues[1] }
                    .toList()

            else -> emptyList()
        }
    }
