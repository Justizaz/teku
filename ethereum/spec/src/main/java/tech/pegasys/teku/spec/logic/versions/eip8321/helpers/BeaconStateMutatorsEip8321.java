package tech.pegasys.teku.spec.logic.versions.eip8321.helpers;

import org.apache.tuweni.bytes.Bytes32;
import tech.pegasys.teku.bls.BLSPublicKey;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.config.SpecConfigGloas;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.MutableBeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.MutableBeaconStateEip8321;
import tech.pegasys.teku.spec.logic.common.helpers.BeaconStateMutators;
import tech.pegasys.teku.spec.logic.versions.gloas.helpers.BeaconStateAccessorsGloas;
import tech.pegasys.teku.spec.logic.versions.gloas.helpers.BeaconStateMutatorsGloas;
import tech.pegasys.teku.spec.logic.versions.gloas.helpers.MiscHelpersGloas;
import tech.pegasys.teku.spec.schemas.SchemaDefinitionsGloas;

import static com.google.common.base.Preconditions.checkArgument;

public class BeaconStateMutatorsEip8321 extends BeaconStateMutatorsGloas {
    public static BeaconStateMutatorsEip8321 required(final BeaconStateMutators beaconStateMutators) {
        checkArgument(
            beaconStateMutators instanceof BeaconStateMutatorsEip8321,
            "Expected %s but it was %s",
            BeaconStateMutatorsEip8321.class,
            beaconStateMutators.getClass());
        return (BeaconStateMutatorsEip8321) beaconStateMutators;
    }

    public BeaconStateMutatorsEip8321(
        final SpecConfigGloas specConfig,
        final MiscHelpersGloas miscHelpers,
        final BeaconStateAccessorsGloas beaconStateAccessors,
        final SchemaDefinitionsGloas schemaDefinitions) {
        super(specConfig, miscHelpers, beaconStateAccessors, schemaDefinitions);
    }

    @Override
    public void addValidatorToRegistry(
        final MutableBeaconState state,
        final BLSPublicKey pubkey,
        final Bytes32 withdrawalCredentials,
        final UInt64 amount) {
        super.addValidatorToRegistry(state, pubkey, withdrawalCredentials, amount);
        final MutableBeaconStateEip8321 stateEip8321 = MutableBeaconStateEip8321.required(state);
        stateEip8321.getRandaoCommitments().append(SszBytes32.of(Bytes32.ZERO));
    }
}
