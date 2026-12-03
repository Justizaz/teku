package tech.pegasys.teku.spec.config;

import tech.pegasys.teku.spec.SpecMilestone;

import java.util.Objects;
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
    public boolean equals(final Object o) {
        if(o == null || getClass() != o.getClass()) {
            return false;
        }
        if(!super.equals(o)) {
            return false;
        }
        SpecConfigEip8321Impl that = (SpecConfigEip8321Impl) o;
        return commitmentRegistrationDelay == that.commitmentRegistrationDelay
            && maxRandaoCommitmentRegistrations == that.maxRandaoCommitmentRegistrations;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            super.hashCode(),
            commitmentRegistrationDelay,
            maxRandaoCommitmentRegistrations);
    }
}
