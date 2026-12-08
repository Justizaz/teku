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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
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
import tech.pegasys.teku.spec.config.SpecConfigEip8321;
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
import tech.pegasys.teku.statetransition.OperationPool;
import tech.pegasys.teku.statetransition.validation.InternalValidationResult;
import tech.pegasys.teku.statetransition.validation.OperationValidator;

class RandaoRegistrationPoolSelectionTest {
  @Test
  void selectsLimitWithoutRemovingExcessOrStateInvalidEntries() {
    final Spec spec = TestSpecFactory.createMinimalEip8321();
    final BLSKeyPair key = BLSTestUtil.randomKeyPair(250);
    final BeaconState preState =
        new DataStructureUtil(TestSpecFactory.createMinimalGloas())
            .randomBeaconStateWithActiveValidators(132, UInt64.ZERO);
    final BeaconStateEip8321 state =
        ((BeaconStateEip8321)
                spec.getGenesisSpec().getStateUpgrade().orElseThrow().upgrade(preState))
            .updatedEip8321(
                m -> {
                  for (int i = 0; i < 132; i++) {
                    final Validator old = m.getValidators().get(i);
                    m.getValidators()
                        .set(
                            i,
                            new Validator(
                                key.getPublicKey(),
                                old.getWithdrawalCredentials(),
                                old.getEffectiveBalance(),
                                old.isSlashed(),
                                old.getActivationEligibilityEpoch(),
                                old.getActivationEpoch(),
                                old.getExitEpoch(),
                                old.getWithdrawableEpoch()));
                  }
                  m.getRandaoCommitments()
                      .set(0, SszBytes32.of(Bytes32.fromHexStringLenient("0x01")));
                  m.getPendingRandaoCommitments()
                      .append(
                          new PendingRandaoCommitment(
                              UInt64.ONE,
                              Bytes32.fromHexStringLenient("0x02"),
                              UInt64.valueOf(10)));
                });
    final var schema =
        BeaconBlockBodySchemaEip8321.required(
                spec.atSlot(state.getSlot()).getSchemaDefinitions().getBeaconBlockBodySchema())
            .getRandaoCommitmentRegistrationsSchema();
    final int max =
        SpecConfigEip8321.required(spec.atSlot(state.getSlot()).getConfig())
            .getMaxRandaoCommitmentRegistrations();
    assertThat(max).isEqualTo(128);
    @SuppressWarnings("unchecked")
    final OperationValidator<SignedRandaoCommitmentRegistration> validator =
        mock(OperationValidator.class);
    when(validator.validateForGossip(any()))
        .thenReturn(SafeFuture.completedFuture(InternalValidationResult.ACCEPT));
    final StubTimeProvider time = StubTimeProvider.withTimeInSeconds(1000);
    final OperationPool<SignedRandaoCommitmentRegistration> pool =
        new MappedOperationPool<>(
            "RegistrationSelectionTest",
            new StubMetricsSystem(),
            slot -> schema,
            validator,
            new StubAsyncRunner(time),
            time);
    final List<SignedRandaoCommitmentRegistration> registrations = new ArrayList<>();
    for (int i = 0; i < 132; i++) {
      final SignedRandaoCommitmentRegistration signed = sign(spec, state, key, i, "0x03");
      registrations.add(signed);
      assertThat(pool.addLocal(signed)).isCompletedWithValue(InternalValidationResult.ACCEPT);
    }
    final List<SignedRandaoCommitmentRegistration> selected =
        BlockOperationSelectorFactory.selectRandaoRegistrations(spec, state, pool, max);
    assertThat(selected).hasSize(128).doesNotHaveDuplicates();
    assertThat(BlockOperationSelectorFactory.selectRandaoRegistrations(spec, state, pool, 132))
        .hasSize(130)
        .doesNotContain(registrations.get(0), registrations.get(1));
    assertThat(pool.getAll()).containsExactlyInAnyOrderElementsOf(registrations);
    final var encoded = schema.createFromElements(selected);
    assertThat(schema.sszDeserialize(encoded.sszSerialize())).isEqualTo(encoded);
    final var duplicate = sign(spec, state, key, 2, "0x04");
    assertThat(pool.addLocal(duplicate))
        .isCompletedWithValueMatching(InternalValidationResult::isIgnore);
    @SuppressWarnings("unchecked")
    final OperationPool<SignedRandaoCommitmentRegistration> duplicates = mock(OperationPool.class);
    when(duplicates.getAll())
        .thenReturn(
            new LinkedHashSet<>(List.of(registrations.get(2), duplicate, registrations.get(3))));
    assertThat(
            BlockOperationSelectorFactory.selectRandaoRegistrations(spec, state, duplicates, 128))
        .containsExactly(registrations.get(2), registrations.get(3));

    pool.removeAll(encoded);
    final List<SignedRandaoCommitmentRegistration> nextBlock =
        BlockOperationSelectorFactory.selectRandaoRegistrations(spec, state, pool, max);
    assertThat(nextBlock).hasSize(2).doesNotHaveDuplicates().doesNotContainAnyElementsOf(selected);
    assertThat(pool.getAll()).containsAll(nextBlock);
  }

  private SignedRandaoCommitmentRegistration sign(
      final Spec spec,
      final BeaconState state,
      final BLSKeyPair key,
      final int index,
      final String commitment) {
    final RandaoCommitmentRegistration message =
        new RandaoCommitmentRegistration(
            UInt64.valueOf(index), Bytes32.fromHexStringLenient(commitment));
    return new SignedRandaoCommitmentRegistration(
        message,
        BLS.sign(
            key.getSecretKey(),
            new SigningRootUtil(spec)
                .signingRootForRandaoCommitmentRegistration(
                    message, state.getGenesisValidatorsRoot())));
  }
}
