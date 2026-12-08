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

package tech.pegasys.teku.validator.coordinator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.LinkedHashSet;
import java.util.List;
import org.apache.tuweni.bytes.Bytes32;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.bls.BLS;
import tech.pegasys.teku.bls.BLSKeyPair;
import tech.pegasys.teku.bls.BLSTestUtil;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.Validator;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.BeaconStateEip8321;
import tech.pegasys.teku.spec.signatures.SigningRootUtil;
import tech.pegasys.teku.spec.util.DataStructureUtil;
import tech.pegasys.teku.statetransition.OperationPool;

class RandaoRegistrationSelectionTest {
  @Test
  void selectsValidUniqueRegistrationsWithoutRemovingFutureEntries() {
    final Spec spec = TestSpecFactory.createMinimalEip8321();
    final BLSKeyPair key = BLSTestUtil.randomKeyPair(100);
    final BeaconState preState =
        new DataStructureUtil(TestSpecFactory.createMinimalGloas())
            .randomBeaconStateWithActiveValidators(1, UInt64.ZERO);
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
    final RandaoCommitmentRegistration message =
        new RandaoCommitmentRegistration(UInt64.ZERO, Bytes32.fromHexStringLenient("0x01"));
    final SignedRandaoCommitmentRegistration valid =
        new SignedRandaoCommitmentRegistration(
            message,
            BLS.sign(
                key.getSecretKey(),
                new SigningRootUtil(spec)
                    .signingRootForRandaoCommitmentRegistration(
                        message, state.getGenesisValidatorsRoot())));
    final SignedRandaoCommitmentRegistration invalid =
        new SignedRandaoCommitmentRegistration(
            message,
            BLS.sign(
                BLSTestUtil.randomKeyPair(101).getSecretKey(),
                new SigningRootUtil(spec)
                    .signingRootForRandaoCommitmentRegistration(
                        message, state.getGenesisValidatorsRoot())));
    final SignedRandaoCommitmentRegistration future =
        new SignedRandaoCommitmentRegistration(
            new RandaoCommitmentRegistration(UInt64.ONE, message.getCommitment()),
            valid.getSignature());
    @SuppressWarnings("unchecked")
    final OperationPool<SignedRandaoCommitmentRegistration> pool = mock(OperationPool.class);
    when(pool.getAll()).thenReturn(new LinkedHashSet<>(List.of(future, invalid, valid)));

    assertThat(BlockOperationSelectorFactory.selectRandaoRegistrations(spec, state, pool, 2))
        .containsExactly(valid);
    assertThat(BlockOperationSelectorFactory.selectRandaoRegistrations(spec, state, pool, 0))
        .isEmpty();
    verify(pool, times(2)).getAll();
    verifyNoMoreInteractions(pool);
  }
}
