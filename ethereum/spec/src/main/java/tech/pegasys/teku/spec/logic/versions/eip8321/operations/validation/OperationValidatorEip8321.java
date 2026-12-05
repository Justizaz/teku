package tech.pegasys.teku.spec.logic.versions.eip8321.operations.validation;

import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.Fork;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.logic.common.helpers.BeaconStateAccessors;
import tech.pegasys.teku.spec.logic.common.helpers.Predicates;
import tech.pegasys.teku.spec.logic.common.operations.validation.AttestationDataValidator;
import tech.pegasys.teku.spec.logic.common.operations.validation.OperationInvalidReason;
import tech.pegasys.teku.spec.logic.common.util.AttestationUtil;
import tech.pegasys.teku.spec.logic.versions.capella.operations.validation.OperationValidatorCapella;
import tech.pegasys.teku.spec.logic.versions.phase0.operations.validation.VoluntaryExitValidator;

import java.util.Optional;

public class OperationValidatorEip8321 extends OperationValidatorCapella {
    private final RandaoCommitmentRegistrationValidator randaoCommitmentRegistrationValidator =
        new RandaoCommitmentRegistrationValidator();

    public OperationValidatorEip8321(
        final Predicates predicates,
        final BeaconStateAccessors beaconStateAccessors,
        final AttestationDataValidator attestationDataValidator,
        final AttestationUtil attestationUtil,
        final VoluntaryExitValidator voluntaryExitValidator) {
        super(
            predicates,
            beaconStateAccessors,
            attestationDataValidator,
            attestationUtil,
            voluntaryExitValidator);
    }

    @Override
    public Optional<OperationInvalidReason> validateRandaoCommitmentRegistration(
        final Fork fork,
        final BeaconState state,
        final RandaoCommitmentRegistration randaoCommitmentRegistration) {
        return randaoCommitmentRegistrationValidator.validate(fork, state, randaoCommitmentRegistration);
    }
}
