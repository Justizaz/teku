package tech.pegasys.teku.spec.config.builder;

import tech.pegasys.teku.spec.config.SpecConfigAndParent;
import tech.pegasys.teku.spec.config.SpecConfigEip8321;
import tech.pegasys.teku.spec.config.SpecConfigEip8321Impl;
import tech.pegasys.teku.spec.config.SpecConfigGloas;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import static com.google.common.base.Preconditions.checkNotNull;

public class Eip8321Builder extends BaseForkBuilder
    implements ForkConfigBuilder<SpecConfigGloas, SpecConfigEip8321> {
    // eip8321 preset
    private Integer commitmentRegistrationDelay;
    private Integer maxRandaoCommitmentRegistrations;

    Eip8321Builder() {}

    @Override
    public SpecConfigAndParent<SpecConfigEip8321> build(
        final SpecConfigAndParent<SpecConfigGloas> specConfigAndParent) {
        return SpecConfigAndParent.of(
            new SpecConfigEip8321Impl(
                specConfigAndParent.specConfig(),
                commitmentRegistrationDelay,
                maxRandaoCommitmentRegistrations),
        specConfigAndParent);
    }

    public Eip8321Builder commitmentRegistrationDelay(final Integer commitmentRegistrationDelay) {
        checkNotNull(commitmentRegistrationDelay);
        this.commitmentRegistrationDelay = commitmentRegistrationDelay;
        return this;
    }

    public Eip8321Builder maxRandaoCommitmentRegistrations(final Integer maxRandaoCommitmentRegistrations) {
        checkNotNull(maxRandaoCommitmentRegistrations);
        this.maxRandaoCommitmentRegistrations = maxRandaoCommitmentRegistrations;
        return this;
    }

    @Override
    public void validate() {
        defaultValuesIfRequired(this);
        validateConstants();
    }

    @Override
    public Map<String, Object> getValidationMap() {
        final Map<String, Object> constants = new HashMap<>();
        constants.put("commitmentRegistrationDelay", commitmentRegistrationDelay);
        constants.put("maxRandaoCommitmentRegistrations", maxRandaoCommitmentRegistrations);
        return constants;
    }

    @Override
    public void addOverridableItemsToRawConfig(final BiConsumer<String, Object> rawConfig) {}
}
