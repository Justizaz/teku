package tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321;

import tech.pegasys.teku.infrastructure.ssz.SszList;
import tech.pegasys.teku.infrastructure.ssz.SszMutableList;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.spec.datastructures.operations.PendingRandaoCommitment;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.MutableBeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.gloas.MutableBeaconStateGloas;

import java.util.Optional;

public interface MutableBeaconStateEip8321 extends MutableBeaconStateGloas, BeaconStateEip8321 {
    static MutableBeaconStateEip8321 required(final MutableBeaconState state) {
        return state
            .toMutableVersionEip8321()
            .orElseThrow(
                () ->
                new IllegalArgumentException(
                    "Expected a Eip8321 state but got: " + state.getClass().getSimpleName()));
    }

    @Override
    BeaconStateEip8321 commitChanges();

    @Override
    default Optional<MutableBeaconStateEip8321> toMutableVersionEip8321() {
        return Optional.of(this);
    }

    @Override
    SszMutableList<SszBytes32> getRandaoCommitments();

    void setRandoaCommitments(SszList<SszBytes32> randaoCommitments);

    @Override
    SszMutableList<PendingRandaoCommitment> getPendingRandaoCommitments();

    void setPendingRandaoCommitments(SszList<PendingRandaoCommitment> pendingRandaoCommitments);
}
