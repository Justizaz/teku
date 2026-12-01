package tech.pegasys.teku.spec.config;

import tech.pegasys.teku.infrastructure.bytes.Bytes4;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.SpecMilestone;

import java.util.Optional;

public class SpecConfigEip8321Impl extends DelegatingSpecConfigGloas implements SpecConfigEip8321 {
    private final int commitmentRegistrationDelay;
    private final int maxRandaoCommitmentRegistrations;

    public SpecConfigEip8321Impl(
        final SpecConfigGloas specConfig,
        final int commitmentRegistrationDelay,
        final int maxRandaoCommitmentRegistrations) {
      super(specConfig);
      this.commitmentRegistrationDelay = commitmentRegistrationDelay;
      this.maxRandaoCommitmentRegistrations = maxRandaoCommitmentRegistrations;
    }

    @Override
    public SpecMilestone getMilestone() {
        return SpecMilestone.EIP8321;
    }

    @Override
    public int getCommitmentRegistrationDelay() {
        return commitmentRegistrationDelay;
    }

    @Override
    public int getMaxRandaoCommitmentRegistrations() {
        return maxRandaoCommitmentRegistrations;
    }

    @Override
    public Optional<SpecConfigEip8321> toVersionEip8321() {
        return Optional.of(this);
    }

    @Override
    public Bytes4 getEip8321ForkVersion() {
        return null;
    }

    @Override
    public UInt64 getEip8321ForkEpoch() {
        return null;
    }
}
