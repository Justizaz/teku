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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.apache.tuweni.bytes.Bytes32;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.bls.BLS;
import tech.pegasys.teku.bls.BLSKeyPair;
import tech.pegasys.teku.bls.BLSSignature;
import tech.pegasys.teku.bls.BLSTestUtil;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.async.StubAsyncRunner;
import tech.pegasys.teku.infrastructure.bytes.Bytes4;
import tech.pegasys.teku.infrastructure.metrics.StubMetricsSystem;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.time.StubTimeProvider;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.constants.Domain;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodySchemaEip8321;
import tech.pegasys.teku.spec.datastructures.operations.PendingRandaoCommitment;
import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.Fork;
import tech.pegasys.teku.spec.datastructures.state.Validator;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.BeaconStateEip8321;
import tech.pegasys.teku.spec.logic.versions.eip8321.block.BlockProcessorEip8321;
import tech.pegasys.teku.spec.signatures.SigningRootUtil;
import tech.pegasys.teku.spec.util.DataStructureUtil;
import tech.pegasys.teku.statetransition.MappedOperationPool;
import tech.pegasys.teku.storage.client.RecentChainData;

class RandaoCommitmentRegistrationGossipValidatorTest {
  private final Spec spec = TestSpecFactory.createMinimalEip8321();
  private final Spec gloas = TestSpecFactory.createMinimalGloas();
  private final BLSKeyPair key = BLSTestUtil.randomKeyPair(100);
  private final Bytes32 commitment = Bytes32.fromHexStringLenient("0x01");
  private final RecentChainData recentChainData = mock(RecentChainData.class);
  private BeaconState gloasState;
  private BeaconStateEip8321 state;
  private RandaoCommitmentRegistrationGossipValidator validator;

  @BeforeEach
  void setUp() {
    gloasState = new DataStructureUtil(gloas).randomBeaconStateWithActiveValidators(4, UInt64.ZERO);
    state =
        ((BeaconStateEip8321)
                spec.getGenesisSpec().getStateUpgrade().orElseThrow().upgrade(gloasState))
            .updatedEip8321(
                mutable -> {
                  for (int i = 0; i < 4; i++) {
                    final Validator old = mutable.getValidators().get(i);
                    mutable
                        .getValidators()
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
                });
    validator = new RandaoCommitmentRegistrationGossipValidator(recentChainData, spec);
  }

  @Test
  void realGossipValidationControlsPoolInsertionAndLocalNotifications() {
    when(recentChainData.getBestState()).thenReturn(Optional.of(SafeFuture.completedFuture(state)));
    final StubTimeProvider time = StubTimeProvider.withTimeInSeconds(1_000_000);
    final MappedOperationPool<SignedRandaoCommitmentRegistration> pool =
        new MappedOperationPool<>(
            "registration",
            new StubMetricsSystem(),
            slot ->
                BeaconBlockBodySchemaEip8321.required(
                        spec.atSlot(slot).getSchemaDefinitions().getBeaconBlockBodySchema())
                    .getRandaoCommitmentRegistrationsSchema(),
            new RandaoCommitmentRegistrationOperationValidator(validator, spec),
            new StubAsyncRunner(time),
            time);
    final List<SignedRandaoCommitmentRegistration> localNotifications = new ArrayList<>();
    pool.subscribeOperationAdded(
        (message, result, fromNetwork) -> {
          if (!fromNetwork && result.isAccept()) {
            localNotifications.add(message);
          }
        });
    final SignedRandaoCommitmentRegistration invalid =
        sign(0, commitment, BLSTestUtil.randomKeyPair(101), state.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration remote =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration local =
        sign(1, commitment, key, state.getGenesisValidatorsRoot());

    assertThat(pool.addRemote(invalid, Optional.empty()).getImmediately().isReject()).isTrue();
    assertThat(pool.size()).isZero();
    assertThat(pool.addRemote(remote, Optional.empty()).getImmediately().isAccept()).isTrue();
    assertThat(pool.addRemote(remote, Optional.empty()).getImmediately().isIgnore()).isTrue();
    assertThat(pool.addLocal(local).getImmediately().isAccept()).isTrue();
    assertThat(pool.addLocal(local).getImmediately().isIgnore()).isTrue();
    assertThat(pool.getAll()).containsExactlyInAnyOrder(remote, local);
    assertThat(localNotifications).containsExactly(local);
  }

  @Test
  void retrievesBestStateAsynchronously() {
    final SafeFuture<BeaconState> head = new SafeFuture<>();
    when(recentChainData.getBestState()).thenReturn(Optional.of(head));
    final SafeFuture<InternalValidationResult> result =
        validator.validateForGossip(sign(0, commitment, key, state.getGenesisValidatorsRoot()));
    assertThat(result).isNotDone();
    head.complete(state);
    assertThat(result).isCompleted();
    assertThat(result.getImmediately().isAccept()).isTrue();
  }

  @Test
  void missingBestStateThrows() {
    when(recentChainData.getBestState()).thenReturn(Optional.empty());
    assertThatThrownBy(
            () ->
                validator.validateForGossip(
                    sign(0, commitment, key, state.getGenesisValidatorsRoot())))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void unknownValidatorIsRejectedBeforeSeenOnSmallerHead() {
    final SignedRandaoCommitmentRegistration signed =
        sign(2, commitment, key, state.getGenesisValidatorsRoot());
    assertThat(validator.validate(state, signed).isAccept()).isTrue();
    final BeaconState smallerGloas =
        new DataStructureUtil(gloas).randomBeaconStateWithActiveValidators(1, UInt64.ZERO);
    final BeaconState smaller =
        spec.getGenesisSpec().getStateUpgrade().orElseThrow().upgrade(smallerGloas);
    when(recentChainData.getBestState())
        .thenReturn(Optional.of(SafeFuture.completedFuture(smaller)));
    assertThat(validator.validateForGossip(signed).getImmediately().isReject()).isTrue();
  }

  @Test
  void acceptsRealSignatureAndIgnoresDuplicate() {
    assertThat(Domain.DOMAIN_RANDAO_COMMITMENT_REGISTRATION)
        .isEqualTo(Bytes4.fromHexString("0x11000000"));
    final SignedRandaoCommitmentRegistration signed =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    assertThat(validator.validate(state, signed).isAccept()).isTrue();
    assertThat(validator.validate(state, signed).isIgnore()).isTrue();
  }

  @Test
  void rejectsInvalidSignaturesWithoutMarkingSeen() {
    assertThat(
            validator
                .validate(
                    state,
                    sign(
                        0,
                        commitment,
                        BLSTestUtil.randomKeyPair(101),
                        state.getGenesisValidatorsRoot()))
                .isReject())
        .isTrue();
    assertThat(validator.validate(state, sign(0, commitment, key, Bytes32.ZERO)).isReject())
        .isTrue();
    assertThat(
            validator
                .validate(state, sign(0, commitment, key, state.getGenesisValidatorsRoot()))
                .isAccept())
        .isTrue();
  }

  @Test
  void gossipAndBlockVerificationAgreeOnRegistrationDomain() {
    final SignedRandaoCommitmentRegistration valid =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    final Bytes32 oldDomain =
        spec.getGenesisSpec()
            .miscHelpers()
            .computeDomain(Bytes4.fromHexString("0x0F000000"), state.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration old =
        new SignedRandaoCommitmentRegistration(
            valid.getMessage(),
            BLS.sign(
                key.getSecretKey(),
                spec.getGenesisSpec()
                    .miscHelpers()
                    .computeSigningRoot(valid.getMessage(), oldDomain)));
    final BlockProcessorEip8321 blockProcessor =
        (BlockProcessorEip8321) spec.getGenesisSpec().getBlockProcessor();
    assertThat(blockProcessor.isRandaoCommitmentRegistrationSignatureValid(state, old)).isFalse();
    assertThat(validator.validate(state, old).isReject()).isTrue();
    assertThat(blockProcessor.isRandaoCommitmentRegistrationSignatureValid(state, valid)).isTrue();
    assertThat(validator.validate(state, valid).isAccept()).isTrue();
  }

  @Test
  void usesGenesisForkVersionRatherThanCurrentForkVersion() {
    final Bytes4 genesisVersion = spec.getGenesisSpecConfig().getGenesisForkVersion();
    final Bytes4 currentVersion = new Bytes4(genesisVersion.getWrappedBytes().not());
    final BeaconStateEip8321 postFork =
        state.updatedEip8321(m -> m.setFork(new Fork(genesisVersion, currentVersion, UInt64.ONE)));
    final SignedRandaoCommitmentRegistration signed =
        sign(0, commitment, key, postFork.getGenesisValidatorsRoot());
    final Bytes32 currentDomain =
        spec.getGenesisSpec()
            .miscHelpers()
            .computeDomain(
                Domain.DOMAIN_RANDAO_COMMITMENT_REGISTRATION,
                currentVersion,
                postFork.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration wrongFork =
        new SignedRandaoCommitmentRegistration(
            signed.getMessage(),
            BLS.sign(
                key.getSecretKey(),
                spec.getGenesisSpec()
                    .miscHelpers()
                    .computeSigningRoot(signed.getMessage(), currentDomain)));
    final BlockProcessorEip8321 blockProcessor =
        (BlockProcessorEip8321) spec.getGenesisSpec().getBlockProcessor();
    assertThat(blockProcessor.isRandaoCommitmentRegistrationSignatureValid(postFork, wrongFork))
        .isFalse();
    assertThat(validator.validate(postFork, wrongFork).isReject()).isTrue();
    assertThat(blockProcessor.isRandaoCommitmentRegistrationSignatureValid(postFork, signed))
        .isTrue();
    assertThat(validator.validate(postFork, signed).isAccept()).isTrue();
  }

  @Test
  void preForkAndOrdering() {
    final SignedRandaoCommitmentRegistration valid =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration zero =
        sign(0, Bytes32.ZERO, key, state.getGenesisValidatorsRoot());
    assertThat(validator.validate(gloasState, zero).isIgnore()).isTrue();
    assertThat(
            validator
                .validate(state, sign(4, commitment, key, state.getGenesisValidatorsRoot()))
                .isReject())
        .isTrue();
    assertThat(validator.validate(state, valid).isAccept()).isTrue();
    assertThat(validator.validate(state, zero).isReject()).isTrue();
    final BeaconStateEip8321 registered = registered(state, 0);
    assertThat(validator.validate(registered, valid).isIgnore()).isTrue();
    final RandaoCommitmentRegistrationGossipValidator fresh =
        new RandaoCommitmentRegistrationGossipValidator(recentChainData, spec);
    final BeaconStateEip8321 pending =
        registered.updatedEip8321(
            m ->
                m.getPendingRandaoCommitments()
                    .append(new PendingRandaoCommitment(UInt64.ZERO, commitment, UInt64.ONE)));
    assertThat(fresh.validate(pending, valid).isIgnore()).isTrue();
    assertThat(fresh.validate(registered, valid).isIgnore()).isTrue();
    assertThat(fresh.validate(state, valid).isAccept()).isTrue();
  }

  @Test
  void alreadyRegisteredIsIgnoredWithoutPopulatingSeenCache() {
    final SignedRandaoCommitmentRegistration valid =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    assertThat(validator.validate(registered(state, 0), valid).isIgnore()).isTrue();
    assertThat(validator.validate(state, valid).isAccept()).isTrue();
  }

  @Test
  void concurrentValidMessagesAcceptExactlyOnce() throws Exception {
    final SignedRandaoCommitmentRegistration signed =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    final List<InternalValidationResult> results = runConcurrently(Collections.nCopies(8, signed));
    assertThat(results.stream().filter(InternalValidationResult::isAccept).count()).isEqualTo(1);
    assertThat(results.stream().filter(InternalValidationResult::isIgnore).count()).isEqualTo(7);
  }

  @Test
  void concurrentInvalidSignatureCannotPreventValidAcceptance() throws Exception {
    final SignedRandaoCommitmentRegistration valid =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration invalid =
        sign(0, commitment, BLSTestUtil.randomKeyPair(101), state.getGenesisValidatorsRoot());
    final List<InternalValidationResult> results = runConcurrently(List.of(valid, invalid));
    assertThat(results.get(0).isAccept()).isTrue();
    assertThat(results.get(1).isReject() || results.get(1).isIgnore()).isTrue();
  }

  @Test
  void pendingWithoutActiveCommitmentIsIgnoredBeforeSignatureValidation() {
    final BeaconStateEip8321 pending =
        state.updatedEip8321(
            m ->
                m.getPendingRandaoCommitments()
                    .append(new PendingRandaoCommitment(UInt64.ZERO, commitment, UInt64.ONE)));
    final SignedRandaoCommitmentRegistration invalid =
        sign(0, commitment, BLSTestUtil.randomKeyPair(101), state.getGenesisValidatorsRoot());
    assertThat(validator.validate(pending, invalid).isIgnore()).isTrue();
    assertThat(validator.validate(registered(pending, 0), invalid).isIgnore()).isTrue();
    assertThat(
            validator
                .validate(state, sign(0, commitment, key, state.getGenesisValidatorsRoot()))
                .isAccept())
        .isTrue();
  }

  private List<InternalValidationResult> runConcurrently(
      final List<SignedRandaoCommitmentRegistration> registrations) throws Exception {
    final CountDownLatch ready = new CountDownLatch(registrations.size());
    final CountDownLatch start = new CountDownLatch(1);
    try (final var executor = Executors.newFixedThreadPool(registrations.size())) {
      final var futures =
          registrations.stream()
              .map(
                  registration ->
                      executor.submit(
                          () -> {
                            ready.countDown();
                            if (!start.await(10, TimeUnit.SECONDS)) {
                              throw new IllegalStateException("Timed out waiting for start");
                            }
                            return validator.validate(state, registration);
                          }))
              .toList();
      try {
        assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
      } finally {
        start.countDown();
      }
      final var results = new ArrayList<InternalValidationResult>();
      for (final var future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }
      return results;
    }
  }

  @Test
  void evictsLeastRecentlyUsed() {
    final RandaoCommitmentRegistrationGossipValidator small =
        new RandaoCommitmentRegistrationGossipValidator(recentChainData, spec, 2);
    final SignedRandaoCommitmentRegistration a =
        sign(0, commitment, key, state.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration b =
        sign(1, commitment, key, state.getGenesisValidatorsRoot());
    final SignedRandaoCommitmentRegistration c =
        sign(2, commitment, key, state.getGenesisValidatorsRoot());
    assertThat(small.validate(state, a).isAccept()).isTrue();
    assertThat(small.validate(state, b).isAccept()).isTrue();
    assertThat(small.validate(state, a).isIgnore()).isTrue();
    assertThat(small.validate(state, c).isAccept()).isTrue();
    assertThat(small.validate(state, a).isIgnore()).isTrue();
    assertThat(small.validate(state, b).isAccept()).isTrue();
  }

  private BeaconStateEip8321 registered(final BeaconStateEip8321 base, final int index) {
    return base.updatedEip8321(m -> m.getRandaoCommitments().set(index, SszBytes32.of(commitment)));
  }

  private SignedRandaoCommitmentRegistration sign(
      final int index, final Bytes32 value, final BLSKeyPair signer, final Bytes32 genesisRoot) {
    final RandaoCommitmentRegistration message =
        new RandaoCommitmentRegistration(UInt64.valueOf(index), value);
    final BLSSignature signature =
        BLS.sign(
            signer.getSecretKey(),
            new SigningRootUtil(spec)
                .signingRootForRandaoCommitmentRegistration(message, genesisRoot));
    return new SignedRandaoCommitmentRegistration(message, signature);
  }
}
