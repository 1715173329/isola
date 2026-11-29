package io.github.nongfsq.isola.core.rules

/**
 * The rule file Isola creates when the engine runs and there is none (roadmap S4,
 * `rules state=missing`). It holds no rules, the three quick-pick templates by the ids the
 * engine documents (CONTROL-API §5 examples: `BUILT_IN_PHOTOS`, …), and no exports. It passes
 * the writer's shape check (`packages` and `mount_dirs_templates`) and ends with a newline.
 * Written with SHA `none` through the `RuleWriter`, so a file that appeared meanwhile is a
 * conflict, never overwritten.
 */
public object NewRuleFile {
    public const val TEXT: String =
        "{\"packages\":[]," +
            "\"mount_dirs_templates\":[" +
            "{\"id\":\"BUILT_IN_PHOTOS\",\"list\":[\"DCIM\",\"Pictures\"],\"title\":\"\"}," +
            "{\"id\":\"BUILT_IN_MUSIC\",\"list\":[\"Music\"],\"title\":\"\"}," +
            "{\"id\":\"BUILT_IN_DOWNLOADS\",\"list\":[\"Download\",\"Documents\"],\"title\":\"\"}]," +
            "\"observers\":[]}\n"

    public fun bytes(): ByteArray = TEXT.toByteArray(Charsets.UTF_8)
}
