package knotary.buildlogic.detekt

import dev.detekt.api.RuleName
import dev.detekt.api.RuleSet
import dev.detekt.api.RuleSetId
import dev.detekt.api.RuleSetProvider

/** The Detekt rules that Knotary needs and Detekt doesn't have. */
class KnotaryRuleSetProvider : RuleSetProvider {
    override val ruleSetId: RuleSetId = RuleSetId(value = "knotary")

    override fun instance(): RuleSet =
        RuleSet(
            id = ruleSetId,
            rules =
                mapOf(
                    RuleName(value = "DomainDestructuring") to ::DomainDestructuring,
                    RuleName(value = "LongComments") to ::LongComments,
                    RuleName(value = "MagicNumberInProperty") to ::MagicNumberInProperty,
                    RuleName(value = "MandatoryBraces") to ::MandatoryBraces,
                    RuleName(value = "NamedCallArguments") to ::NamedCallArguments,
                    RuleName(value = "SealedWhenElse") to ::SealedWhenElse,
                    RuleName(value = "UnsafeAs") to ::UnsafeAs,
                    RuleName(value = "UnseededRandom") to ::UnseededRandom,
                ),
        )
}
