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

package tech.pegasys.teku.services.beaconchain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.Optional;
import org.apache.tuweni.bytes.Bytes32;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.bls.BLS;
import tech.pegasys.teku.bls.BLSKeyPair;
import tech.pegasys.teku.bls.BLSTestUtil;
import tech.pegasys.teku.infrastructure.async.AsyncRunner;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.metrics.StubMetricsSystem;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.time.TimeProvider;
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
import tech.pegasys.teku.statetransition.block.BlockImporter;
import tech.pegasys.teku.storage.client.RecentChainData;

class RandaoRegistrationControllerTest {
  @Test
  void initializedPoolUsesHeadValidationAndBlockSlotSchema() throws Exception {
    final Spec spec = TestSpecFactory.createMinimalEip8321();
    final Spec gloas = TestSpecFactory.createMinimalGloas();
    final BLSKeyPair key = BLSTestUtil.randomKeyPair(100);
    final BeaconState preState =
        new DataStructureUtil(gloas).randomBeaconStateWithActiveValidators(1, UInt64.ZERO);
    final BeaconStateEip8321 state =
        ((BeaconStateEip8321)
                spec.getGenesisSpec().getStateUpgrade().orElseThrow().upgrade(preState))
            .updatedEip8321(
                mutable -> {
                  final Validator old = mutable.getValidators().get(0);
                  mutable
                      .getValidators()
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
    final SignedRandaoCommitmentRegistration registration =
        new SignedRandaoCommitmentRegistration(
            message,
            BLS.sign(
                key.getSecretKey(),
                new SigningRootUtil(spec)
                    .signingRootForRandaoCommitmentRegistration(
                        message, state.getGenesisValidatorsRoot())));
    final RecentChainData chainData = mock(RecentChainData.class);
    final TimeProvider time = mock(TimeProvider.class);
    when(time.getTimeInSeconds()).thenReturn(UInt64.valueOf(1_000_000));
    final BeaconChainController controller = mock(BeaconChainController.class, CALLS_REAL_METHODS);
    controller.spec = spec;
    controller.recentChainData = chainData;
    controller.blockImporter = mock(BlockImporter.class);
    controller.metricsSystem = new StubMetricsSystem();
    controller.timeProvider = time;
    final Field runner = BeaconChainController.class.getDeclaredField("operationPoolAsyncRunner");
    runner.setAccessible(true);
    runner.set(controller, mock(AsyncRunner.class));
    controller.beaconBlockSchemaSupplier =
        slot -> spec.atSlot(slot).getSchemaDefinitions().getBeaconBlockBodySchema();

    controller.initRandaoCommitmentRegistrationPool();
    when(chainData.getBestState()).thenReturn(Optional.of(SafeFuture.completedFuture(preState)));
    assertThat(
            controller
                .randaoCommitmentRegistrationPool
                .addLocal(registration)
                .getImmediately()
                .isIgnore())
        .isTrue();
    assertThat(controller.randaoCommitmentRegistrationPool.size()).isZero();

    when(chainData.getBestState()).thenReturn(Optional.of(SafeFuture.completedFuture(state)));
    assertThat(
            controller
                .randaoCommitmentRegistrationPool
                .addLocal(registration)
                .getImmediately()
                .isAccept())
        .isTrue();
    assertThat(
            controller
                .randaoCommitmentRegistrationPool
                .addRemote(registration, Optional.empty())
                .getImmediately()
                .isIgnore())
        .isTrue();
    assertThat(controller.randaoCommitmentRegistrationPool.getItemsForBlock(state, 1))
        .containsExactly(registration);
    final BeaconStateEip8321 registered =
        state.updatedEip8321(
            mutable ->
                mutable.getRandaoCommitments().set(0, SszBytes32.of(message.getCommitment())));
    assertThat(controller.randaoCommitmentRegistrationPool.getItemsForBlock(registered, 1))
        .isEmpty();
    assertThat(controller.randaoCommitmentRegistrationPool.size()).isZero();
  }
}
