/*
 * Copyright (c) 2026 Consensys Incorporated. All rights reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package tech.pegasys.teku.statetransition.validation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.apache.tuweni.bytes.Bytes32;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.bls.BLS;
import tech.pegasys.teku.bls.BLSKeyPair;
import tech.pegasys.teku.bls.BLSTestUtil;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.async.StubAsyncRunner;
import tech.pegasys.teku.infrastructure.metrics.StubMetricsSystem;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.time.StubTimeProvider;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodySchemaEip8321;
import tech.pegasys.teku.spec.datastructures.operations.PendingRandaoCommitment;
import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.Validator;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.BeaconStateEip8321;
import tech.pegasys.teku.spec.signatures.SigningRootUtil;
import tech.pegasys.teku.spec.util.DataStructureUtil;
import tech.pegasys.teku.statetransition.MappedOperationPool;

class RandaoCommitmentRegistrationOperationValidatorTest {
  @Test
  void revalidatesStateAndSignatureWithoutGossipSeenCache() {
    final Spec spec = TestSpecFactory.createMinimalEip8321();
    final Spec gloas = TestSpecFactory.createMinimalGloas();
    final BLSKeyPair key = BLSTestUtil.randomKeyPair(100);
    final BeaconState preState =
        new DataStructureUtil(gloas).randomBeaconStateWithActiveValidators(1, UInt64.ZERO);
    final BeaconStateEip8321 state =
        ((BeaconStateEip8321)
                spec.getGenesisSpec().getStateUpgrade().orElseThrow().upgrade(preState))
            .updatedEip8321(
                m -> {
                  final Validator old = m.getValidators().get(0);
                  m.getValidators()
                      .set(
                          0,
                          new Validator(
                              key.getPublicKey(),
                              old.getWithdrawalCredentials(),
                              old.getEffectiveBalance(),
                              old.isSlashed(),
                              old.getActivationEligibilityEpoch(),
                              old.getActivationEpoch(),
                              old.getExitEpoch(),
                              old.getWithdrawableEpoch()));
                });
    final Bytes32 commitment = Bytes32.fromHexStringLenient("0x01");
    final RandaoCommitmentRegistration message =
        new RandaoCommitmentRegistration(UInt64.ZERO, commitment);
    final SignedRandaoCommitmentRegistration signed =
        new SignedRandaoCommitmentRegistration(
            message,
            BLS.sign(
                key.getSecretKey(),
                new SigningRootUtil(spec)
                    .signingRootForRandaoCommitmentRegistration(
                        message, state.getGenesisValidatorsRoot())));
    final RandaoCommitmentRegistrationGossipValidator gossip =
        mock(RandaoCommitmentRegistrationGossipValidator.class);
    final RandaoCommitmentRegistrationOperationValidator validator =
        new RandaoCommitmentRegistrationOperationValidator(gossip, spec);

    assertThat(validator.validateForBlockInclusion(state, signed)).isEmpty();
    assertThat(validator.validateForBlockInclusion(state, signed)).isEmpty();
    final SignedRandaoCommitmentRegistration badSignature =
        new SignedRandaoCommitmentRegistration(
            message,
            BLS.sign(
                BLSTestUtil.randomKeyPair(101).getSecretKey(),
                new SigningRootUtil(spec)
                    .signingRootForRandaoCommitmentRegistration(
                        message, state.getGenesisValidatorsRoot())));
    assertThat(validator.validateForBlockInclusion(state, badSignature)).isPresent();
    assertThat(
            validator.validateForBlockInclusion(
                state.updatedEip8321(
                    m -> m.getRandaoCommitments().set(0, SszBytes32.of(commitment))),
                signed))
        .isPresent();
    assertThat(
            validator.validateForBlockInclusion(
                state.updatedEip8321(
                    m ->
                        m.getPendingRandaoCommitments()
                            .append(
                                new PendingRandaoCommitment(UInt64.ZERO, commitment, UInt64.ONE))),
                signed))
        .isPresent();
    assertThat(
            validator.validateForBlockInclusion(
                state,
                new SignedRandaoCommitmentRegistration(
                    new RandaoCommitmentRegistration(UInt64.valueOf(99), commitment),
                    signed.getSignature())))
        .isPresent();
    assertThat(
            validator.validateForBlockInclusion(
                state,
                new SignedRandaoCommitmentRegistration(
                    new RandaoCommitmentRegistration(UInt64.ZERO, Bytes32.ZERO),
                    signed.getSignature())))
        .isPresent();
    assertThat(validator.validateForBlockInclusion(preState, signed)).isPresent();
    when(gossip.validateForGossip(signed))
        .thenReturn(SafeFuture.completedFuture(InternalValidationResult.ACCEPT));
    final StubTimeProvider time = StubTimeProvider.withTimeInSeconds(1_000_000);
    final MappedOperationPool<SignedRandaoCommitmentRegistration> pool =
        new MappedOperationPool<>(
            "registration",
            new StubMetricsSystem(),
            slot ->
                BeaconBlockBodySchemaEip8321.required(
                        spec.atSlot(slot).getSchemaDefinitions().getBeaconBlockBodySchema())
                    .getRandaoCommitmentRegistrationsSchema(),
            validator,
            new StubAsyncRunner(time),
            time);
    assertThat(pool.addLocal(signed)).isCompletedWithValue(InternalValidationResult.ACCEPT);
    assertThat(pool.getItemsForBlock(state, 1)).containsExactly(signed);
    final BeaconStateEip8321 pending =
        state.updatedEip8321(
            m ->
                m.getPendingRandaoCommitments()
                    .append(new PendingRandaoCommitment(UInt64.ZERO, commitment, UInt64.ONE)));
    assertThat(pool.getItemsForBlock(pending, 1)).isEmpty();
    assertThat(pool.size()).isZero();
  }
}
