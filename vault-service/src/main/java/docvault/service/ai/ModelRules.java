package docvault.service.ai;

import docvault.job.contract.JobLimits;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** The checks of the models and prices of one provider. Each one is a pure function. */
final class ModelRules {

    /** The form that the gateway takes (docs/spec/04, section 22). */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._:/@+-]{1,128}");

    private ModelRules() {}

    static boolean areModelsValid(List<ModelEntry> models) {
        long names = models.stream().map(ModelEntry::name).distinct().count();
        return !models.isEmpty()
                && names == models.size()
                && models.stream().allMatch(ModelRules::isProfileValid);
    }

    private static boolean isProfileValid(ModelEntry model) {
        OptionalInt context = Values.tokens(model.contextTokens());
        OptionalInt output = outputTokens(model);
        return NAME.matcher(model.name()).matches()
                && areUsesValid(model.uses())
                && context.isPresent()
                && output.isPresent()
                && output.getAsInt() < context.getAsInt()
                && Values.constant(OutputTokenField.class, model.outputTokenField()).isPresent()
                && Values.constant(AnswerFormat.class, model.answerFormat()).isPresent()
                && Values.yesOrNo(model.sendTemperature()).isPresent()
                && Values.yesOrNo(model.images()).isPresent()
                && Values.yesOrNo(model.thinks()).isPresent()
                && Values.ratio(model.charsPerToken()).isPresent();
    }

    private static boolean areUsesValid(List<String> uses) {
        return !uses.isEmpty()
                && new HashSet<>(uses).size() == uses.size()
                && uses.stream().allMatch(use -> Values.constant(ModelUse.class, use).isPresent());
    }

    /** The only value of a profile with a default. */
    private static OptionalInt outputTokens(ModelEntry model) {
        return model.maxOutputTokens().isEmpty()
                ? OptionalInt.of(JobLimits.MAX_OUTPUT_TOKENS_PER_CALL)
                : Values.tokens(model.maxOutputTokens());
    }

    static boolean hasPrice(ModelEntry model) {
        return !model.price().inputMicrosPerMillion().isEmpty()
                && !model.price().outputMicrosPerMillion().isEmpty();
    }

    /** A missing price is another fault, so it counts as good here. */
    static boolean isPriceValid(ModelEntry model, LocalDate today) {
        ModelEntry.Price price = model.price();
        return !hasPrice(model)
                || (Values.micros(price.inputMicrosPerMillion()).isPresent()
                        && Values.micros(price.outputMicrosPerMillion()).isPresent()
                        && Values.pastDate(price.observedAt(), today).isPresent());
    }

    /** Of a missing price nobody asks for the address. */
    static boolean isSourceValid(ModelEntry model) {
        return !hasPrice(model) || Values.isPlainAddress(model.price().source());
    }

    /** Only for an entry without a fault. */
    static AiModel read(ModelEntry entry) {
        ModelEntry.Price price = entry.price();
        return new AiModel(
                new ModelProfile(
                        entry.name(),
                        Values.tokens(entry.contextTokens()).orElseThrow(),
                        Values.constant(OutputTokenField.class, entry.outputTokenField())
                                .orElseThrow(),
                        outputTokens(entry).orElseThrow(),
                        Values.yesOrNo(entry.sendTemperature()).orElseThrow(),
                        Values.constant(AnswerFormat.class, entry.answerFormat()).orElseThrow(),
                        Values.yesOrNo(entry.images()).orElseThrow(),
                        Values.yesOrNo(entry.thinks()).orElseThrow(),
                        Values.ratio(entry.charsPerToken()).orElseThrow()),
                entry.uses().stream().map(ModelUse::valueOf).collect(Collectors.toSet()),
                new ModelPrice(
                        Values.micros(price.inputMicrosPerMillion()).orElseThrow(),
                        Values.micros(price.outputMicrosPerMillion()).orElseThrow(),
                        price.source(),
                        Values.date(price.observedAt()).orElseThrow()));
    }
}
