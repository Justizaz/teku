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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.apache.tuweni.bytes.Bytes32;
import org.apache.tuweni.units.bigints.UInt256;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.bls.BLS;
import tech.pegasys.teku.bls.BLSSignatureVerifier;
import tech.pegasys.teku.ethereum.performance.trackers.BlockProductionPerformance;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.async.StubAsyncRunner;
import tech.pegasys.teku.infrastructure.metrics.StubMetricsSystem;
import tech.pegasys.teku.infrastructure.ssz.primitive.SszBytes32;
import tech.pegasys.teku.infrastructure.time.StubTimeProvider;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.cache.IndexedAttestationCache;
import tech.pegasys.teku.spec.config.SpecConfigEip8321;
import tech.pegasys.teku.spec.datastructures.blocks.BeaconBlock;
import tech.pegasys.teku.spec.datastructures.blocks.SignedBlockAndState;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodyEip8321;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodySchemaEip8321;
import tech.pegasys.teku.spec.datastructures.builder.versions.gloas.BuilderConfig;
import tech.pegasys.teku.spec.datastructures.execution.ExecutionPayloadResult;
import tech.pegasys.teku.spec.datastructures.execution.GetPayloadResponse;
import tech.pegasys.teku.spec.datastructures.forkchoice.ForkChoiceNode;
import tech.pegasys.teku.spec.datastructures.operations.AttesterSlashing;
import tech.pegasys.teku.spec.datastructures.operations.ProposerSlashing;
import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedBlsToExecutionChange;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedVoluntaryExit;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.versions.eip8321.BeaconStateEip8321;
import tech.pegasys.teku.spec.executionlayer.ExecutionLayerBlockProductionManager;
import tech.pegasys.teku.spec.generator.ChainBuilder;
import tech.pegasys.teku.spec.signatures.SigningRootUtil;
import tech.pegasys.teku.spec.util.DataStructureUtil;
import tech.pegasys.teku.statetransition.MappedOperationPool;
import tech.pegasys.teku.statetransition.OperationPool;
import tech.pegasys.teku.statetransition.attestation.AggregatingAttestationPool;
import tech.pegasys.teku.statetransition.execution.ExecutionPayloadBidManager;
import tech.pegasys.teku.statetransition.execution.ExecutionPayloadBidManager.BidForBlock;
import tech.pegasys.teku.statetransition.execution.ExecutionPayloadManager;
import tech.pegasys.teku.statetransition.forkchoice.ForkChoiceNotifier;
import tech.pegasys.teku.statetransition.payloadattestation.PayloadAttestationPool;
import tech.pegasys.teku.statetransition.synccommittee.SyncCommitteeContributionPool;
import tech.pegasys.teku.statetransition.validation.InternalValidationResult;
import tech.pegasys.teku.statetransition.validation.RandaoCommitmentRegistrationGossipValidator;
import tech.pegasys.teku.statetransition.validation.RandaoCommitmentRegistrationOperationValidator;
import tech.pegasys.teku.storage.storageSystem.InMemoryStorageSystemBuilder;
import tech.pegasys.teku.storage.storageSystem.StorageSystem;
import tech.pegasys.teku.validator.api.ClientGraffitiAppendFormat;

class RandaoRegistrationEndToEndTest {
  @Test
  @SuppressWarnings("unchecked")
  void registrationFlowsFromPoolThroughBlockAndEpochActivation() throws Exception {
    final Spec spec = TestSpecFactory.createMinimalWithEip8321ForkEpoch(UInt64.ONE);
    try (final StorageSystem storage = InMemoryStorageSystemBuilder.buildDefault(16, spec)) {
      final ChainBuilder chain = storage.chainBuilder();
      storage.chainUpdater().initializeGenesis();
      final UInt64 forkSlot = spec.computeStartSlotAtEpoch(UInt64.ONE);
      final SignedBlockAndState parent =
          storage.chainUpdater().advanceChainUntil(forkSlot.longValue());
      storage.chainUpdater().updateBestBlock(parent);
      final UInt64 slot = forkSlot.plus(1);
      final BeaconState preState = spec.processSlots(parent.getState(), slot);
      final BeaconStateEip8321 upgraded = BeaconStateEip8321.required(preState);
      final BeaconBlock original = chain.generateBlockAtSlot(slot).getBlock().getMessage();
      final BeaconBlockBodyEip8321 originalBody =
          BeaconBlockBodyEip8321.required(original.getBody());
      final var schema = BeaconBlockBodySchemaEip8321.required(originalBody.getSchema());
      final Bytes32 commitment = Bytes32.fromHexStringLenient("0x1234");
      final var message = new RandaoCommitmentRegistration(UInt64.ONE, commitment);
      final var key = chain.getValidatorKeys().get(1);
      final var registration =
          new SignedRandaoCommitmentRegistration(
              message,
              BLS.sign(
                  key.getSecretKey(),
                  new SigningRootUtil(spec)
                      .signingRootForRandaoCommitmentRegistration(
                          message, preState.getGenesisValidatorsRoot())));
      final StubMetricsSystem metrics = new StubMetricsSystem();
      final StubTimeProvider time = StubTimeProvider.withTimeInSeconds(1000);
      final OperationPool<SignedRandaoCommitmentRegistration> pool =
          new MappedOperationPool<>(
              "randao_e2e",
              metrics,
              __ -> schema.getRandaoCommitmentRegistrationsSchema(),
              new RandaoCommitmentRegistrationOperationValidator(
                  new RandaoCommitmentRegistrationGossipValidator(storage.recentChainData(), spec),
                  spec),
              new StubAsyncRunner(time),
              time);
      assertThat(pool.addLocal(registration).getImmediately())
          .isEqualTo(InternalValidationResult.ACCEPT);

      final AggregatingAttestationPool attestations = mock(AggregatingAttestationPool.class);
      final OperationPool<AttesterSlashing> attesterSlashings = mock(OperationPool.class);
      final OperationPool<ProposerSlashing> proposerSlashings = mock(OperationPool.class);
      final OperationPool<SignedVoluntaryExit> exits = mock(OperationPool.class);
      final OperationPool<SignedBlsToExecutionChange> blsChanges = mock(OperationPool.class);
      final SyncCommitteeContributionPool sync = mock(SyncCommitteeContributionPool.class);
      final PayloadAttestationPool payloadAttestations = mock(PayloadAttestationPool.class);
      final DepositProvider deposits = mock(DepositProvider.class);
      final Eth1DataCache eth1 = mock(Eth1DataCache.class);
      final ForkChoiceNotifier forkChoice = mock(ForkChoiceNotifier.class);
      final ExecutionLayerBlockProductionManager execution =
          mock(ExecutionLayerBlockProductionManager.class);
      final ExecutionPayloadBidManager bids = mock(ExecutionPayloadBidManager.class);
      final ExecutionPayloadManager requests = mock(ExecutionPayloadManager.class);
      final var data = new DataStructureUtil(spec);
      final var payloadContext = data.randomPayloadExecutionContext(false);
      when(forkChoice.getPayloadId(any(), any()))
          .thenReturn(SafeFuture.completedFuture(Optional.of(payloadContext)));
      when(requests.getParentExecutionRequestsForBlock(any(), any(), any()))
          .thenReturn(SafeFuture.completedFuture(originalBody.getParentExecutionRequests()));
      when(execution.initiateBlockProduction(any(), any(), anyBoolean(), any(), any()))
          .thenReturn(
              ExecutionPayloadResult.createForLocalFlow(
                  payloadContext,
                  SafeFuture.completedFuture(
                      new GetPayloadResponse(data.randomExecutionPayload()))));
      when(bids.getBidForBlock(any(), any(), any(), any(), any(), any(), any()))
          .thenReturn(
              SafeFuture.completedFuture(
                  new BidForBlock(
                      originalBody.getSignedExecutionPayloadBid(),
                      UInt256.ZERO,
                      Optional.empty())));
      when(eth1.getEth1Vote(any())).thenReturn(originalBody.getEth1Data());
      when(attestations.getAttestationsForBlock(any(), any()))
          .thenReturn(originalBody.getAttestations());
      when(attesterSlashings.getItemsForBlock(any(), anyInt(), any(), any()))
          .thenReturn(originalBody.getAttesterSlashings());
      when(proposerSlashings.getItemsForBlock(any(), anyInt(), any(), any()))
          .thenReturn(originalBody.getProposerSlashings());
      when(exits.getItemsForBlock(any(), anyInt(), any(), any()))
          .thenReturn(originalBody.getVoluntaryExits());
      when(blsChanges.getItemsForBlock(any(), anyInt()))
          .thenReturn(originalBody.getBlsToExecutionChanges());
      when(deposits.getDeposits(any(), any())).thenReturn(originalBody.getDeposits());
      when(sync.createSyncAggregateForBlock(any(), any()))
          .thenReturn(originalBody.getSyncAggregate());
      when(payloadAttestations.getPayloadAttestationsForBlock(any(), any()))
          .thenReturn(originalBody.getPayloadAttestations());
      final var factory =
          new BlockOperationSelectorFactory(
              spec,
              attestations,
              attesterSlashings,
              proposerSlashings,
              exits,
              blsChanges,
              sync,
              payloadAttestations,
              deposits,
              eth1,
              new GraffitiBuilder(ClientGraffitiAppendFormat.DISABLED),
              forkChoice,
              execution,
              bids,
              requests,
              metrics,
              time,
              pool);
      final var context =
          new BlockProductionContext(
              slot,
              preState,
              ForkChoiceNode.createFull(original.getParentRoot()),
              upgraded.getLatestBlockHash(),
              originalBody.getRandaoReveal(),
              Optional.of(originalBody.getGraffiti()),
              false,
              Optional.of(BuilderConfig.NO_OP),
              BlockProductionPerformance.NOOP);
      final int proposerIndex = spec.getBeaconProposerIndex(preState, slot);
      final BeaconStateEip8321 registeredState =
          upgraded.updatedEip8321(
              state -> state.getRandaoCommitments().set(proposerIndex, SszBytes32.of(commitment)));
      final var registeredContext =
          new BlockProductionContext(
              slot,
              registeredState,
              context.parentForkChoiceNode(),
              context.parentExecutionBlockHash(),
              context.randaoReveal(),
              context.graffiti(),
              false,
              context.builderConfig(),
              context.blockProductionPerformance());
      final BlockFactory blockFactory = new MilestoneBasedBlockFactory(spec, factory);
      assertThatThrownBy(() -> blockFactory.createUnsignedBlock(registeredContext).getImmediately())
          .hasRootCauseInstanceOf(IllegalStateException.class)
          .hasStackTraceContaining("hash-chain reveal material is unavailable");
      final var registeredWithPayload =
          new BlockProductionContext(
              slot,
              registeredState,
              context.parentForkChoiceNode(),
              context.parentExecutionBlockHash(),
              context.randaoReveal(),
              context.graffiti(),
              true,
              context.builderConfig(),
              context.blockProductionPerformance());
      assertThatThrownBy(
              () -> blockFactory.createUnsignedBlock(registeredWithPayload).getImmediately())
          .hasRootCauseInstanceOf(IllegalStateException.class)
          .hasStackTraceContaining("hash-chain reveal material is unavailable");
      final BeaconBlock unregisteredBlock =
          blockFactory.createUnsignedBlock(context).getImmediately().blockContainer().getBlock();
      assertThat(BeaconBlockBodyEip8321.required(unregisteredBlock.getBody()).getHashChainReveal())
          .isEqualTo(Bytes32.ZERO);
      final int otherIndex = (proposerIndex + 1) % upgraded.getRandaoCommitments().size();
      final BeaconStateEip8321 otherRegistered =
          upgraded.updatedEip8321(
              state -> state.getRandaoCommitments().set(otherIndex, SszBytes32.of(commitment)));
      final var otherContext =
          new BlockProductionContext(
              slot,
              otherRegistered,
              context.parentForkChoiceNode(),
              context.parentExecutionBlockHash(),
              context.randaoReveal(),
              context.graffiti(),
              false,
              context.builderConfig(),
              context.blockProductionPerformance());
      assertThat(blockFactory.createUnsignedBlock(otherContext).getImmediately().blockContainer())
          .isNotNull();
      final BeaconBlockBodyEip8321 body =
          BeaconBlockBodyEip8321.required(
              schema.createBlockBody(factory.createSelector(context)).getImmediately());
      assertThat(body.getRandaoCommitmentRegistrations()).containsExactly(registration);
      final BeaconBlock block =
          new BeaconBlock(
              original.getSchema(),
              slot,
              original.getProposerIndex(),
              original.getParentRoot(),
              original.getStateRoot(),
              body);
      final BeaconStateEip8321 post =
          BeaconStateEip8321.required(
              spec.getBlockProcessor(slot)
                  .processUnsignedBlock(
                      preState,
                      block,
                      IndexedAttestationCache.NOOP,
                      BLSSignatureVerifier.SIMPLE,
                      Optional.empty()));
      final UInt64 activationEpoch =
          spec.computeEpochAtSlot(slot)
              .plus(
                  SpecConfigEip8321.required(spec.atSlot(slot).getConfig())
                      .getCommitmentRegistrationDelay());
      assertThat(upgraded.getPendingRandaoCommitments()).isEmpty();
      assertThat(post.getPendingRandaoCommitments()).hasSize(1);
      assertThat(post.getPendingRandaoCommitments().get(0).getActivationEpoch())
          .isEqualTo(activationEpoch);
      assertThat(post.getPendingRandaoCommitments().get(0).getCommitment()).isEqualTo(commitment);
      assertThat(post.getRandaoCommitments().get(1).get()).isEqualTo(Bytes32.ZERO);
      final BeaconStateEip8321 before =
          BeaconStateEip8321.required(
              spec.processSlots(post, spec.computeStartSlotAtEpoch(activationEpoch).minus(1)));
      assertThat(before.getRandaoCommitments().get(1).get()).isEqualTo(Bytes32.ZERO);
      final BeaconStateEip8321 activated =
          BeaconStateEip8321.required(
              spec.processSlots(before, spec.computeStartSlotAtEpoch(activationEpoch)));
      assertThat(activated.getRandaoCommitments().get(1).get()).isEqualTo(commitment);
      assertThat(activated.getPendingRandaoCommitments()).isEmpty();
    }
  }
}
