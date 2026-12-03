package tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321;

import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.ssz.schema.SszListSchema;
import tech.pegasys.teku.infrastructure.ssz.schema.SszSchema;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.BeaconBlockBodySchema;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.gloas.BeaconBlockBodySchemaGloas;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;

import java.util.Optional;

import static com.google.common.base.Preconditions.checkArgument;

public interface BeaconBlockBodySchemaEip8321<T extends BeaconBlockBodyEip8321>
    extends BeaconBlockBodySchemaGloas<T> {

    static BeaconBlockBodySchemaEip8321<?> required(final BeaconBlockBodySchema<?> schema) {
        checkArgument(
            schema instanceof BeaconBlockBodySchemaEip8321<?>,
            "Expected a BeaconBlockBodySchemaEip8321 but was %s",
            schema.getClass());
        return (BeaconBlockBodySchemaEip8321<?>) schema;
    }

    SszSchema<SszBytes32> getHashChainRevealSchema();

    SszListSchema<SignedRandaoCommitmentRegistration, ?> getRandaoCommitmentRegistrationsSchema();

    @Override
    default Optional<BeaconBlockBodySchemaEip8321<?>> toVersionEip8321() {
        return Optional.of(this);
    }
}
