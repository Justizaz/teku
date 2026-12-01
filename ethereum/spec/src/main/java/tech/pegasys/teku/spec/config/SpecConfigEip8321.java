package tech.pegasys.teku.spec.config;

import java.util.Optional;

public interface SpecConfigEip8321 extends SpecConfigGloas {
    static SpecConfigEip8321 required(final SpecConfig specConfig) {
        return specConfig
            .toVersionEip8321()
            .orElseThrow(
                () ->
                    new IllegalArgumentException(
                        "Expected EIP-8321 spec config but got: "
                            + specConfig.getClass().getSimpleName()));
    }

    int getCommitmentRegistrationDelay();

    int getMaxRandaoCommitmentRegistrations();

    @Override
    Optional<SpecConfigEip8321> toVersionEip8321();
}
