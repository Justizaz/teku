package tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321;

import org.apache.tuweni.bytes.Bytes32;
import tech.pegasys.teku.infrastructure.ssz.SszList;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.BeaconBlockBody;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.gloas.BeaconBlockBodyGloas;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;

import java.util.Optional;

public interface BeaconBlockBodyEip8321 extends BeaconBlockBodyGloas {
    static BeaconBlockBodyEip8321 required(final BeaconBlockBody body) {
        if(body instanceof BeaconBlockBodyEip8321) {
            return (BeaconBlockBodyEip8321) body;
        }
        throw new IllegalArgumentException(
            "Expected Eip8321 block body but got " + body.getClass().getSimpleName());
    }

    @Override
    BeaconBlockBodySchemaEip8321<?> getSchema();

    Bytes32 getHashChainReveal();

    SszBytes32 getHashChainRevealSsz();

    SszList<SignedRandaoCommitmentRegistration> getRandaoCommitmentRegistrations();

    @Override
    default Optional<SszList<SignedRandaoCommitmentRegistration>> getOptionalRandaoCommitmentRegistrations() {
        return Optional.of(getRandaoCommitmentRegistrations());
    }

    @Override
    default Optional<BeaconBlockBodyEip8321> toVersionEip8321() {
        return Optional.of(this);
    }
}
