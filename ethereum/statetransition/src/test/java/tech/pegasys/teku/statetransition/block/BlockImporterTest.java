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

package tech.pegasys.teku.statetransition.block;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static tech.pegasys.teku.infrastructure.async.SafeFutureAssert.safeJoin;

import java.util.List;
import java.util.Optional;
import org.apache.tuweni.bytes.Bytes32;
import org.hyperledger.besu.plugin.services.MetricsSystem;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tech.pegasys.teku.bls.BLSKeyGenerator;
import tech.pegasys.teku.bls.BLSKeyPair;
import tech.pegasys.teku.bls.BLSSignatureVerifier;
import tech.pegasys.teku.ethereum.execution.types.Eth1Address;
import tech.pegasys.teku.infrastructure.async.AsyncRunner;
import tech.pegasys.teku.infrastructure.async.ExceptionThrowingFutureSupplier;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.async.eventthread.InlineEventThread;
import tech.pegasys.teku.infrastructure.metrics.StubMetricsSystem;
import tech.pegasys.teku.infrastructure.ssz.SszList;
import tech.pegasys.teku.infrastructure.time.StubTimeProvider;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.config.SpecConfig;
import tech.pegasys.teku.spec.datastructures.blocks.BeaconBlock;
import tech.pegasys.teku.spec.datastructures.blocks.SignedBeaconBlock;
import tech.pegasys.teku.spec.datastructures.blocks.SignedBlockAndState;
import tech.pegasys.teku.spec.datastructures.blocks.StateAndBlockSummary;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.BeaconBlockBody;
import tech.pegasys.teku.spec.datastructures.blocks.blockbody.versions.eip8321.BeaconBlockBodySchemaEip8321;
import tech.pegasys.teku.spec.datastructures.interop.MockStartValidatorKeyPairFactory;
import tech.pegasys.teku.spec.datastructures.operations.Attestation;
import tech.pegasys.teku.spec.datastructures.operations.RandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.operations.SignedBlsToExecutionChange;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.Checkpoint;
import tech.pegasys.teku.spec.datastructures.state.CheckpointState;
import tech.pegasys.teku.spec.datastructures.state.beaconstate.BeaconState;
import tech.pegasys.teku.spec.executionlayer.ExecutionLayerChannel;
import tech.pegasys.teku.spec.generator.AttestationGenerator;
import tech.pegasys.teku.spec.generator.BlsToExecutionChangeGenerator;
import tech.pegasys.teku.spec.generator.ChainBuilder;
import tech.pegasys.teku.spec.generator.ChainBuilder.BlockOptions;
import tech.pegasys.teku.spec.logic.common.statetransition.results.BlockImportResult;
import tech.pegasys.teku.spec.logic.common.statetransition.results.BlockImportResult.FailureReason;
import tech.pegasys.teku.spec.signatures.Signer;
import tech.pegasys.teku.spec.util.DataStructureUtil;
import tech.pegasys.teku.statetransition.MappedOperationPool;
import tech.pegasys.teku.statetransition.forkchoice.ForkChoice;
import tech.pegasys.teku.statetransition.forkchoice.ForkChoiceNotifier;
import tech.pegasys.teku.statetransition.forkchoice.MergeTransitionBlockValidator;
import tech.pegasys.teku.statetransition.forkchoice.NoopForkChoiceNotifier;
import tech.pegasys.teku.statetransition.validation.InternalValidationResult;
import tech.pegasys.teku.statetransition.validation.OperationValidator;
import tech.pegasys.teku.storage.client.ChainUpdater;
import tech.pegasys.teku.storage.client.MemoryOnlyRecentChainData;
import tech.pegasys.teku.storage.client.RecentChainData;
import tech.pegasys.teku.storage.storageSystem.InMemoryStorageSystemBuilder;
import tech.pegasys.teku.storage.storageSystem.StorageSystem;
import tech.pegasys.teku.storage.store.UpdatableStore.StoreTransaction;
import tech.pegasys.teku.weaksubjectivity.WeakSubjectivityValidator;
import tech.pegasys.teku.weaksubjectivity.config.WeakSubjectivityConfig;

public class BlockImporterTest {
  private final AsyncRunner asyncRunner = mock(AsyncRunner.class);
  private final Spec spec =
      TestSpecFactory.createMinimalPhase0(
          builder -> builder.blsSignatureVerifier(BLSSignatureVerifier.NOOP));
  private final SpecConfig genesisConfig = spec.getGenesisSpecConfig();
  private final List<BLSKeyPair> validatorKeys = BLSKeyGenerator.generateKeyPairs(8);
  private final ReceivedBlockEventsChannel receivedBlockEventsChannelPublisher =
      mock(ReceivedBlockEventsChannel.class);
  private final RecentChainData recentChainData =
      MemoryOnlyRecentChainData.builder().specProvider(spec).build();
  private final WeakSubjectivityValidator weakSubjectivityValidator =
      mock(WeakSubjectivityValidator.class);
  private final ForkChoiceNotifier forkChoiceNotifier = new NoopForkChoiceNotifier();
  private final MergeTransitionBlockValidator transitionBlockValidator =
      new MergeTransitionBlockValidator(spec, recentChainData);

  private final MetricsSystem metricsSystem = new StubMetricsSystem();
  private final ForkChoice forkChoice =
      new ForkChoice(
          spec,
          new InlineEventThread(),
          recentChainData,
          forkChoiceNotifier,
          transitionBlockValidator,
          metricsSystem);
  private final ChainBuilder localChainBuilder = ChainBuilder.create(spec, validatorKeys);
  private final ChainUpdater localChainUpdater =
      new ChainUpdater(recentChainData, localChainBuilder, spec);

  private final RecentChainData otherStorage = MemoryOnlyRecentChainData.create();
  private final ChainBuilder otherChainBuilder = ChainBuilder.create(spec, validatorKeys);
  private final ChainUpdater otherChainUpdater =
      new ChainUpdater(otherStorage, otherChainBuilder, spec);

  private final BlockImporter blockImporter =
      new BlockImporter(
          asyncRunner,
          spec,
          receivedBlockEventsChannelPublisher,
          recentChainData,
          forkChoice,
          weakSubjectivityValidator,
          ExecutionLayerChannel.NOOP);

  @BeforeEach
  public void setup() {
    // prepare a synchronous async runner
    doAnswer(
            invocation -> {
              final ExceptionThrowingFutureSupplier<?> task = invocation.getArgument(0);
              return SafeFuture.completedFuture(SafeFuture.of(task.get()).join());
            })
        .when(asyncRunner)
        .runAsync((ExceptionThrowingFutureSupplier<?>) any());

    otherChainUpdater.initializeGenesis(false);
    localChainUpdater.initializeGenesis(false);
    when(weakSubjectivityValidator.isBlockValid(any(), any())).thenReturn(true);
  }

  @Test
  public void importBlock_success() throws Exception {
    final SignedBlockAndState block = otherChainBuilder.generateBlockAtSlot(UInt64.ONE);
    localChainUpdater.setCurrentSlot(UInt64.ONE);

    final BlockImportResult result = blockImporter.importBlock(block.getBlock()).get();
    assertWeakSubjectivityWasChecked();
    assertSuccessfulResult(result);
  }

  @Test
  public void importBlock_errorDuringWeakSubjectivityCheck() throws Exception {
    final SignedBlockAndState block = otherChainBuilder.generateBlockAtSlot(UInt64.ONE);
    localChainUpdater.setCurrentSlot(UInt64.ONE);
    doThrow(new RuntimeException("oops"))
        .when(weakSubjectivityValidator)
        .validateLatestFinalizedCheckpoint(any(), any());

    final BlockImportResult result = blockImporter.importBlock(block.getBlock()).get();
    assertWeakSubjectivityWasChecked();
    assertImportFailed(result, FailureReason.INTERNAL_ERROR);
  }

  @Test
  public void importBlock_alreadyInChain() throws Exception {
    final SignedBlockAndState block = otherChainBuilder.generateBlockAtSlot(UInt64.ONE);
    localChainUpdater.setCurrentSlot(UInt64.ONE);

    assertThat(blockImporter.importBlock(block.getBlock()).get().isSuccessful()).isTrue();
    BlockImportResult result = blockImporter.importBlock(block.getBlock()).get();
    assertSuccessfulResult(result);
  }

  @Test
  public void importBlock_latestFinalizedBlock() throws Exception {
    final SignedBlockAndState lastBlockAndState =
        localChainUpdater.advanceChainUntil(genesisConfig.getSlotsPerEpoch());
    localChainUpdater.updateBestBlock(lastBlockAndState);

    // Update finalized epoch
    final StoreTransaction tx = recentChainData.startStoreTransaction();
    final Bytes32 bestRoot = recentChainData.getBestBlockRoot().orElseThrow();
    final UInt64 bestEpoch = spec.computeEpochAtSlot(recentChainData.getHeadSlot());
    assertThat(bestEpoch).isEqualTo(SpecConfig.GENESIS_EPOCH.plus(1));
    final Checkpoint finalized = new Checkpoint(bestEpoch, bestRoot);
    tx.setFinalizedCheckpoint(finalized, false);
    tx.commit().join();

    // Known blocks should report as successfully imported
    final BlockImportResult result = blockImporter.importBlock(lastBlockAndState.getBlock()).get();
    assertSuccessfulResult(result, false);
  }

  @Test
  public void importBlock_knownBlockOlderThanLatestFinalized() throws Exception {
    UInt64 startingSlot = recentChainData.getHeadSlot();
    final SignedBlockAndState blockAndState =
        localChainUpdater.advanceChainUntil(genesisConfig.getSlotsPerEpoch());
    localChainUpdater.updateBestBlock(blockAndState);

    // Update finalized epoch
    final StoreTransaction tx = recentChainData.startStoreTransaction();
    final Bytes32 bestRoot = recentChainData.getBestBlockRoot().orElseThrow();
    final UInt64 bestEpoch = spec.computeEpochAtSlot(recentChainData.getHeadSlot());
    assertThat(bestEpoch).isEqualTo(SpecConfig.GENESIS_EPOCH.plus(1));
    final Checkpoint finalized = new Checkpoint(bestEpoch, bestRoot);
    tx.setFinalizedCheckpoint(finalized, false);
    tx.commit().join();

    // Import a block prior to the latest finalized block
    final BlockImportResult result =
        blockImporter.importBlock(localChainBuilder.getBlockAtSlot(startingSlot.plus(1))).get();
    assertImportFailed(result, FailureReason.UNKNOWN_PARENT);
  }

  @Test
  public void importBlock_parentBlockFromSameSlot() throws Exception {
    // First import a valid block at slot 1
    final SignedBlockAndState blockAndState = otherChainBuilder.generateBlockAtSlot(UInt64.ONE);
    localChainUpdater.setCurrentSlot(blockAndState.getSlot());
    assertSuccessfulResult(blockImporter.importBlock(blockAndState.getBlock()).get());

    // Now create an alternate block 1 with the real block one as the parent block
    final BeaconBlock invalidAncestryUnsignedBlock =
        new BeaconBlock(
            spec.getGenesisSchemaDefinitions().getBeaconBlockSchema(),
            blockAndState.getBlock().getSlot(),
            blockAndState.getBlock().getMessage().getProposerIndex(),
            blockAndState.getBlock().getMessage().hashTreeRoot(),
            blockAndState.getBlock().getMessage().getStateRoot(),
            blockAndState.getBlock().getMessage().getBody());
    final Signer signer =
        localChainBuilder.getSigner(
            blockAndState.getBlock().getMessage().getProposerIndex().intValue());
    final SignedBeaconBlock invalidAncestryBlock =
        SignedBeaconBlock.create(
            spec,
            invalidAncestryUnsignedBlock,
            signer
                .signBlock(
                    invalidAncestryUnsignedBlock, otherStorage.getCurrentForkInfo().orElseThrow())
                .join());

    final BlockImportResult result = blockImporter.importBlock(invalidAncestryBlock).get();
    assertThat(result.isSuccessful()).isFalse();
    assertThat(result.getFailureReason())
        .isEqualTo(BlockImportResult.FAILED_INVALID_ANCESTRY.getFailureReason());
  }

  @Test
  public void importBlock_fromFuture() throws Exception {
    final SignedBeaconBlock block = otherChainBuilder.generateBlockAtSlot(UInt64.ONE).getBlock();

    final BlockImportResult result = blockImporter.importBlock(block).get();
    assertImportFailed(result, FailureReason.BLOCK_IS_FROM_FUTURE);
  }

  @Test
  public void importBlock_unknownParent() throws Exception {
    final SignedBlockAndState blockAndState = otherChainUpdater.advanceChainUntil(2);
    localChainUpdater.setCurrentSlot(blockAndState.getSlot());

    final BlockImportResult result = blockImporter.importBlock(blockAndState.getBlock()).get();
    assertImportFailed(result, FailureReason.UNKNOWN_PARENT);
  }

  @Test
  public void importBlock_wrongChain() throws Exception {
    final SignedBlockAndState blockAndState =
        localChainUpdater.advanceChainUntil(recentChainData.getHeadSlot().plus(3));
    localChainUpdater.updateBestBlock(blockAndState);
    UInt64 localChainHeadSlot = blockAndState.getSlot();

    // Update finalized epoch
    final StoreTransaction tx = recentChainData.startStoreTransaction();
    final Bytes32 finalizedRoot = recentChainData.getBestBlockRoot().orElseThrow();
    final UInt64 finalizedEpoch = UInt64.ONE;
    final Checkpoint finalized = new Checkpoint(finalizedEpoch, finalizedRoot);
    tx.setFinalizedCheckpoint(finalized, false);
    tx.commit().join();

    // Now create a new block that is not descendant from the finalized block
    AttestationGenerator attestationGenerator = new AttestationGenerator(spec, validatorKeys);
    final StateAndBlockSummary stateAndBlockSummary =
        safeJoin(otherStorage.getChainHead().orElseThrow().asStateAndBlockSummary());
    final Attestation attestation = attestationGenerator.validAttestation(stateAndBlockSummary);
    final SignedBeaconBlock block =
        otherChainBuilder
            .generateBlockAtSlot(
                localChainHeadSlot, BlockOptions.create().addAttestation(attestation))
            .getBlock();

    final BlockImportResult result = blockImporter.importBlock(block).get();
    assertImportFailed(result, FailureReason.UNKNOWN_PARENT);
  }

  @Test
  public void importBlock_invalidStateTransition() throws Exception {
    final SignedBeaconBlock block = otherChainBuilder.generateBlockAtSlot(UInt64.ONE).getBlock();
    SignedBeaconBlock newBlock =
        SignedBeaconBlock.create(
            spec, block.getMessage().withStateRoot(Bytes32.ZERO), block.getSignature());
    localChainUpdater.setCurrentSlot(block.getSlot());

    final BlockImportResult result = blockImporter.importBlock(newBlock).get();
    assertImportFailed(result, FailureReason.FAILED_STATE_TRANSITION);
  }

  @Test
  public void importBlock_weakSubjectivityFailure_wrongAncestor() throws Exception {
    final UInt64 wsEpoch = UInt64.valueOf(10);
    final UInt64 wsEpochSlot = this.spec.computeStartSlotAtEpoch(wsEpoch);
    final SignedBlockAndState wsBlock = localChainBuilder.generateBlockAtSlot(wsEpochSlot);
    final SignedBlockAndState otherBlock =
        otherChainBuilder.generateBlockAtSlot(wsEpochSlot.plus(1));

    final Spec spec = TestSpecFactory.createMinimalPhase0();
    final Checkpoint wsCheckpoint = new Checkpoint(wsEpoch, wsBlock.getRoot());
    final WeakSubjectivityConfig wsConfig =
        WeakSubjectivityConfig.builder()
            .specProvider(spec)
            .weakSubjectivityCheckpoint(wsCheckpoint)
            .build();
    final WeakSubjectivityValidator weakSubjectivityValidator =
        WeakSubjectivityValidator.lenient(wsConfig);
    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            recentChainData,
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    final BlockImportResult result = blockImporter.importBlock(otherBlock.getBlock()).get();
    assertImportFailed(result, FailureReason.FAILED_WEAK_SUBJECTIVITY_CHECKS);
  }

  @Test
  public void importBlock_weakSubjectivityChecksPass() throws Exception {
    final UInt64 wsEpoch = UInt64.valueOf(10);
    final UInt64 wsEpochSlot = this.spec.computeStartSlotAtEpoch(wsEpoch);
    final SignedBlockAndState wsBlock = localChainBuilder.generateBlockAtSlot(wsEpochSlot);
    final SignedBlockAndState nextBlock =
        localChainBuilder.generateBlockAtSlot(wsEpochSlot.plus(1));
    localChainUpdater.saveBlock(nextBlock);
    localChainUpdater.updateBestBlock(nextBlock);
    localChainUpdater.setCurrentSlot(wsEpochSlot.plus(1));

    final Spec spec = TestSpecFactory.createMinimalPhase0();
    final Checkpoint wsCheckpoint = new Checkpoint(wsEpoch, wsBlock.getRoot());
    final WeakSubjectivityConfig wsConfig =
        WeakSubjectivityConfig.builder()
            .specProvider(spec)
            .weakSubjectivityCheckpoint(wsCheckpoint)
            .build();
    final WeakSubjectivityValidator weakSubjectivityValidator =
        WeakSubjectivityValidator.lenient(wsConfig);
    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            recentChainData,
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    // Import wsBlock
    final BlockImportResult result = blockImporter.importBlock(wsBlock.getBlock()).get();
    assertSuccessfulResult(result);
    // Known blocks should report as successfully imported
    final BlockImportResult result2 = blockImporter.importBlock(nextBlock.getBlock()).get();
    assertSuccessfulResult(result2, false);
  }

  @Test
  public void importBlock_runWSPChecks() throws Exception {
    final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault();
    final SignedBlockAndState genesis = storageSystem.chainUpdater().initializeGenesis();
    final ForkChoice forkChoice =
        new ForkChoice(
            spec,
            new InlineEventThread(),
            storageSystem.recentChainData(),
            forkChoiceNotifier,
            transitionBlockValidator,
            storageSystem.getMetricsSystem());
    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            storageSystem.recentChainData(),
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    // The current slot is far ahead of the block being imported
    final UInt64 wsPeriod = UInt64.valueOf(10);
    when(weakSubjectivityValidator.getWSPeriod(any())).thenReturn(Optional.of(wsPeriod));
    final UInt64 currentSlot = spec.computeStartSlotAtEpoch(wsPeriod).plus(1);
    storageSystem.chainUpdater().setCurrentSlot(currentSlot);

    final SignedBlockAndState blockToImport = storageSystem.chainBuilder().generateBlockAtSlot(1);

    // Import wsBlock
    final BlockImportResult result = blockImporter.importBlock(blockToImport.getBlock()).get();
    assertSuccessfulResult(result);

    // Verify ws period checks were run
    final CheckpointState finalizedCheckpointState =
        CheckpointState.create(
            spec,
            new Checkpoint(UInt64.ZERO, genesis.getRoot()),
            genesis.getBlock(),
            genesis.getState());
    verify(weakSubjectivityValidator)
        .validateLatestFinalizedCheckpoint(finalizedCheckpointState, currentSlot);
  }

  @Test
  public void importBlock_nonFinalizingChain_runWSPChecks() throws Exception {
    final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault();
    final SignedBlockAndState genesis = storageSystem.chainUpdater().initializeGenesis();
    final ForkChoice forkChoice =
        new ForkChoice(
            spec,
            new InlineEventThread(),
            storageSystem.recentChainData(),
            forkChoiceNotifier,
            transitionBlockValidator,
            storageSystem.getMetricsSystem());
    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            storageSystem.recentChainData(),
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    // Set current time to be several WSP's ahead of finalized checkpoint
    final UInt64 wsPeriod = UInt64.valueOf(10);
    final UInt64 wsPeriodInSlots = wsPeriod.times(genesisConfig.getSlotsPerEpoch());
    when(weakSubjectivityValidator.getWSPeriod(any())).thenReturn(Optional.of(wsPeriod));
    final UInt64 currentSlot = wsPeriodInSlots.times(3).plus(1);
    storageSystem.chainUpdater().setCurrentSlot(currentSlot);

    // Add a recent block
    final SignedBlockAndState recentBlock =
        storageSystem.chainUpdater().advanceChain(currentSlot.minus(wsPeriodInSlots).minus(1));
    storageSystem.chainUpdater().updateBestBlock(recentBlock);

    // Import block new block
    final SignedBlockAndState blockToImport =
        storageSystem.chainBuilder().generateBlockAtSlot(currentSlot);

    // Import wsBlock
    final BlockImportResult result = blockImporter.importBlock(blockToImport.getBlock()).get();
    assertSuccessfulResult(result);

    // Verify ws period checks were run
    final CheckpointState finalizedCheckpointState =
        CheckpointState.create(
            spec,
            new Checkpoint(UInt64.ZERO, genesis.getRoot()),
            genesis.getBlock(),
            genesis.getState());
    verify(weakSubjectivityValidator)
        .validateLatestFinalizedCheckpoint(finalizedCheckpointState, currentSlot);
  }

  @Test
  public void importBlock_nonFinalizingChain_skipWSPChecks() throws Exception {
    final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault();
    storageSystem.chainUpdater().initializeGenesis();
    final ForkChoice forkChoice =
        new ForkChoice(
            spec,
            new InlineEventThread(),
            storageSystem.recentChainData(),
            forkChoiceNotifier,
            transitionBlockValidator,
            storageSystem.getMetricsSystem());
    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            storageSystem.recentChainData(),
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    // Set current time to be several WSP's ahead of finalized checkpoint
    final UInt64 wsPeriod = UInt64.valueOf(10);
    final UInt64 wsPeriodInSlots = wsPeriod.times(genesisConfig.getSlotsPerEpoch());
    when(weakSubjectivityValidator.getWSPeriod(any())).thenReturn(Optional.of(wsPeriod));
    final UInt64 currentSlot = wsPeriodInSlots.times(3).plus(1);
    storageSystem.chainUpdater().setCurrentSlot(currentSlot);

    // Add a recent block
    final SignedBlockAndState recentBlock =
        storageSystem.chainUpdater().advanceChain(currentSlot.minus(wsPeriodInSlots));
    storageSystem.chainUpdater().updateBestBlock(recentBlock);

    // Import block new block
    final SignedBlockAndState blockToImport =
        storageSystem.chainBuilder().generateBlockAtSlot(currentSlot);

    // Import wsBlock
    final BlockImportResult result = blockImporter.importBlock(blockToImport.getBlock()).get();
    assertSuccessfulResult(result);

    // Verify ws period checks were skipped
    verify(weakSubjectivityValidator, never()).validateLatestFinalizedCheckpoint(any(), any());
  }

  @Test
  public void getLatestCheckpointState_initialCall() {
    final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault();
    final ForkChoice forkChoice =
        new ForkChoice(
            spec,
            new InlineEventThread(),
            storageSystem.recentChainData(),
            forkChoiceNotifier,
            transitionBlockValidator,
            storageSystem.getMetricsSystem());
    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            storageSystem.recentChainData(),
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    final SignedBlockAndState genesis = storageSystem.chainUpdater().initializeGenesis();

    SafeFuture<CheckpointState> result = blockImporter.getLatestCheckpointState();
    assertThat(result).isCompleted();
    assertThat(safeJoin(result).getRoot()).isEqualTo(genesis.getRoot());

    // Second call should be the same
    result = blockImporter.getLatestCheckpointState();
    assertThat(result).isCompleted();
    assertThat(safeJoin(result).getRoot()).isEqualTo(genesis.getRoot());
  }

  @Test
  public void getLatestCheckpointState_shouldPullUpdatedFinalizedCheckpoint() {
    final StorageSystem storageSystem = InMemoryStorageSystemBuilder.buildDefault();
    final ForkChoice forkChoice =
        new ForkChoice(
            spec,
            new InlineEventThread(),
            storageSystem.recentChainData(),
            forkChoiceNotifier,
            transitionBlockValidator,
            storageSystem.getMetricsSystem());
    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            storageSystem.recentChainData(),
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    final SignedBlockAndState genesis = storageSystem.chainUpdater().initializeGenesis();

    // Pull genesis checkpoint
    SafeFuture<CheckpointState> result = blockImporter.getLatestCheckpointState();
    assertThat(result).isCompleted();
    assertThat(safeJoin(result).getRoot()).isEqualTo(genesis.getRoot());

    // Update latest finalized
    final UInt64 newFinalizedEpoch = UInt64.valueOf(2);
    final SignedBlockAndState newFinalizedBlock =
        storageSystem.chainUpdater().advanceChain(spec.computeStartSlotAtEpoch(newFinalizedEpoch));
    storageSystem.chainUpdater().finalizeEpoch(newFinalizedEpoch);

    // Second call should pull new finalized checkpoint
    result = blockImporter.getLatestCheckpointState();
    assertThat(result).isCompleted();
    assertThat(safeJoin(result).getEpoch()).isEqualTo(newFinalizedEpoch);
    assertThat(safeJoin(result).getRoot()).isEqualTo(newFinalizedBlock.getRoot());
  }

  @SuppressWarnings("unchecked")
  @Test
  public void importBlock_validBlsToExecutionChanges() throws Exception {
    final int numOfValidators = 3;
    // Using same keys used on InMemoryStorageSystemBuilder
    final List<BLSKeyPair> validatorKeys =
        new MockStartValidatorKeyPairFactory().generateKeyPairs(0, numOfValidators);
    final Spec spec = TestSpecFactory.createMinimalCapella();

    final StorageSystem storageSystem =
        InMemoryStorageSystemBuilder.create()
            .specProvider(spec)
            .numberOfValidators(numOfValidators)
            .build();
    storageSystem.chainUpdater().initializeGenesis();

    final ForkChoice forkChoice =
        new ForkChoice(
            spec,
            new InlineEventThread(),
            storageSystem.recentChainData(),
            forkChoiceNotifier,
            transitionBlockValidator,
            storageSystem.getMetricsSystem());

    final BlockImporter blockImporter =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            storageSystem.recentChainData(),
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);

    final VerifiedBlockOperationsListener<SignedBlsToExecutionChange> operationsListener =
        mock(VerifiedBlockOperationsListener.class);
    blockImporter.subscribeToVerifiedBlockBlsToExecutionChanges(operationsListener);

    // Set current time to be several WSP's ahead of finalized checkpoint
    final UInt64 wsPeriod = UInt64.valueOf(10);
    final UInt64 wsPeriodInSlots = wsPeriod.times(genesisConfig.getSlotsPerEpoch());
    when(weakSubjectivityValidator.getWSPeriod(any())).thenReturn(Optional.of(wsPeriod));
    final UInt64 currentSlot = wsPeriodInSlots.times(3).plus(1);
    storageSystem.chainUpdater().setCurrentSlot(currentSlot);

    final BlsToExecutionChangeGenerator blsToExecutionChangeGenerator =
        new BlsToExecutionChangeGenerator(
            spec,
            storageSystem
                .recentChainData()
                .getGenesisData()
                .orElseThrow()
                .getGenesisValidatorsRoot());

    final BLSKeyPair blsKeyPair = validatorKeys.get(0);
    final SignedBlsToExecutionChange signedBlsToExecutionChange =
        blsToExecutionChangeGenerator.createAndSign(
            UInt64.ZERO, blsKeyPair, Eth1Address.ZERO, UInt64.ZERO);

    final SignedBlockAndState signedBlockAndState =
        storageSystem
            .chainBuilder()
            .generateBlockAtSlot(
                currentSlot.minus(wsPeriodInSlots),
                BlockOptions.create()
                    .setBlsToExecutionChanges(
                        blsToExecutionChangeGenerator.asSszList(
                            UInt64.ZERO, signedBlsToExecutionChange)));

    final BlockImportResult result =
        blockImporter.importBlock(signedBlockAndState.getBlock()).get();
    assertSuccessfulResult(result);

    // Verify that subscribers are notified of the BlsToExecutionChange in the block
    final ArgumentCaptor<SszList<SignedBlsToExecutionChange>> argumentCaptor =
        ArgumentCaptor.forClass(SszList.class);
    verify(operationsListener).onOperationsFromBlock(argumentCaptor.capture());
    assertThat(argumentCaptor.getValue()).hasSize(1).contains(signedBlsToExecutionChange);
  }

  @Test
  void importBlock_canonicalRegistrationNotifications() {
    checkRegistrationNotification(true, true, true);
  }

  @Test
  void importBlock_nonCanonicalRegistrationNotifications() {
    checkRegistrationNotification(true, false, false);
  }

  @Test
  void importBlock_failedRegistrationNotifications() {
    checkRegistrationNotification(false, false, false);
  }

  @SuppressWarnings("unchecked")
  @Test
  void importBlock_removesOnlyRegistrationsFromCanonicalBlocks() {
    final ForkChoice forkChoice = mock(ForkChoice.class);
    final BlockImporter importer =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            recentChainData,
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);
    final Spec eipSpec = TestSpecFactory.createMinimalEip8321();
    final DataStructureUtil data = new DataStructureUtil(eipSpec);
    final BeaconBlockBodySchemaEip8321<?> schema =
        BeaconBlockBodySchemaEip8321.required(
            eipSpec.atSlot(UInt64.ONE).getSchemaDefinitions().getBeaconBlockBodySchema());
    final OperationValidator<SignedRandaoCommitmentRegistration> validator =
        mock(OperationValidator.class);
    when(validator.validateForGossip(any()))
        .thenReturn(SafeFuture.completedFuture(InternalValidationResult.ACCEPT));
    when(validator.validateForBlockInclusion(any(), any())).thenReturn(Optional.empty());
    final MappedOperationPool<SignedRandaoCommitmentRegistration> pool =
        new MappedOperationPool<>(
            "registrationSequenceTest",
            metricsSystem,
            __ -> schema.getRandaoCommitmentRegistrationsSchema(),
            validator,
            asyncRunner,
            StubTimeProvider.withTimeInSeconds(1_000_000));
    importer.subscribeToVerifiedBlockRandaoCommitmentRegistrations(pool::removeAll);

    final SignedRandaoCommitmentRegistration canonical = registration(data, 1);
    final SignedRandaoCommitmentRegistration rejected = registration(data, 2);
    final SignedRandaoCommitmentRegistration noncanonical = registration(data, 3);
    final SignedRandaoCommitmentRegistration unrelated = registration(data, 4);
    for (final SignedRandaoCommitmentRegistration registration :
        List.of(canonical, rejected, noncanonical, unrelated)) {
      assertThat(safeJoin(pool.addLocal(registration))).isEqualTo(InternalValidationResult.ACCEPT);
    }
    final BeaconState state = mock(BeaconState.class);
    when(state.getSlot()).thenReturn(UInt64.ONE);
    localChainUpdater.setCurrentSlot(UInt64.ONE);

    final SignedBeaconBlock rejectedBlock = registrationBlock(data, schema, rejected, 1);
    when(forkChoice.onBlock(any(), any(), any(), any()))
        .thenReturn(SafeFuture.completedFuture(BlockImportResult.FAILED_UNKNOWN_PARENT));
    assertThat(safeJoin(importer.importBlock(rejectedBlock)).isSuccessful()).isFalse();
    assertThat(pool.getItemsForBlock(state, 10))
        .containsExactlyInAnyOrder(canonical, rejected, noncanonical, unrelated);

    final SignedBeaconBlock noncanonicalBlock = registrationBlock(data, schema, noncanonical, 2);
    final BlockImportResult noncanonicalResult = BlockImportResult.successful(noncanonicalBlock);
    when(forkChoice.onBlock(any(), any(), any(), any()))
        .thenReturn(SafeFuture.completedFuture(noncanonicalResult));
    assertThat(safeJoin(importer.importBlock(noncanonicalBlock)).isBlockOnCanonicalChain())
        .isFalse();
    assertThat(pool.getItemsForBlock(state, 10))
        .containsExactlyInAnyOrder(canonical, rejected, noncanonical, unrelated);

    final SignedBeaconBlock canonicalBlock = registrationBlock(data, schema, canonical, 3);
    final BlockImportResult canonicalResult = BlockImportResult.successful(canonicalBlock);
    canonicalResult.markAsCanonical();
    when(forkChoice.onBlock(any(), any(), any(), any()))
        .thenReturn(SafeFuture.completedFuture(canonicalResult));
    assertThat(safeJoin(importer.importBlock(canonicalBlock)).isBlockOnCanonicalChain()).isTrue();
    assertThat(pool.getItemsForBlock(state, 10))
        .containsExactlyInAnyOrder(rejected, noncanonical, unrelated);
  }

  private SignedRandaoCommitmentRegistration registration(
      final DataStructureUtil data, final int id) {
    return new SignedRandaoCommitmentRegistration(
        new RandaoCommitmentRegistration(
            UInt64.valueOf(id), Bytes32.fromHexStringLenient("0x0" + id)),
        data.randomSignature());
  }

  private SignedBeaconBlock registrationBlock(
      final DataStructureUtil data,
      final BeaconBlockBodySchemaEip8321<?> schema,
      final SignedRandaoCommitmentRegistration registration,
      final int id) {
    final SignedBeaconBlock block = mock(SignedBeaconBlock.class);
    final BeaconBlock message = mock(BeaconBlock.class);
    final BeaconBlockBody body =
        data.randomBeaconBlockBody(
            UInt64.ONE,
            builder ->
                builder.randaoCommitmentRegistrations(
                    schema
                        .getRandaoCommitmentRegistrationsSchema()
                        .createFromElements(List.of(registration))));
    when(block.getRoot()).thenReturn(Bytes32.fromHexStringLenient("0x0" + id));
    when(block.getSlot()).thenReturn(UInt64.ONE);
    when(block.getMessage()).thenReturn(message);
    when(message.getBody()).thenReturn(body);
    return block;
  }

  @SuppressWarnings("unchecked")
  private void checkRegistrationNotification(
      final boolean successful, final boolean canonical, final boolean expectNotification) {
    final ForkChoice forkChoice = mock(ForkChoice.class);
    final BlockImporter importer =
        new BlockImporter(
            asyncRunner,
            spec,
            receivedBlockEventsChannelPublisher,
            recentChainData,
            forkChoice,
            weakSubjectivityValidator,
            ExecutionLayerChannel.NOOP);
    final VerifiedBlockOperationsListener<SignedRandaoCommitmentRegistration> listener =
        mock(VerifiedBlockOperationsListener.class);
    importer.subscribeToVerifiedBlockRandaoCommitmentRegistrations(listener);

    final SignedBeaconBlock block = mock(SignedBeaconBlock.class);
    final BeaconBlock message = mock(BeaconBlock.class);
    final Spec eipSpec = TestSpecFactory.createMinimalEip8321();
    final DataStructureUtil data = new DataStructureUtil(eipSpec);
    final SignedRandaoCommitmentRegistration included =
        new SignedRandaoCommitmentRegistration(
            new RandaoCommitmentRegistration(UInt64.ONE, Bytes32.fromHexStringLenient("0x01")),
            data.randomSignature());
    final SignedRandaoCommitmentRegistration other =
        new SignedRandaoCommitmentRegistration(
            new RandaoCommitmentRegistration(
                UInt64.valueOf(2), Bytes32.fromHexStringLenient("0x02")),
            data.randomSignature());
    final BeaconBlockBodySchemaEip8321<?> schema =
        BeaconBlockBodySchemaEip8321.required(
            eipSpec.atSlot(UInt64.ONE).getSchemaDefinitions().getBeaconBlockBodySchema());
    final SszList<SignedRandaoCommitmentRegistration> registrations =
        schema.getRandaoCommitmentRegistrationsSchema().createFromElements(List.of(included));
    final BeaconBlockBody body =
        data.randomBeaconBlockBody(
            UInt64.ONE, builder -> builder.randaoCommitmentRegistrations(registrations));
    final OperationValidator<SignedRandaoCommitmentRegistration> validator =
        mock(OperationValidator.class);
    when(validator.validateForGossip(any()))
        .thenReturn(SafeFuture.completedFuture(InternalValidationResult.ACCEPT));
    final MappedOperationPool<SignedRandaoCommitmentRegistration> pool =
        new MappedOperationPool<>(
            "registrationTest",
            metricsSystem,
            __ -> schema.getRandaoCommitmentRegistrationsSchema(),
            validator,
            asyncRunner,
            StubTimeProvider.withTimeInSeconds(1_000_000));
    assertThat(safeJoin(pool.addLocal(included))).isEqualTo(InternalValidationResult.ACCEPT);
    assertThat(safeJoin(pool.addLocal(other))).isEqualTo(InternalValidationResult.ACCEPT);
    importer.subscribeToVerifiedBlockRandaoCommitmentRegistrations(pool::removeAll);
    when(block.getRoot()).thenReturn(Bytes32.fromHexStringLenient("0x1234"));
    when(block.getSlot()).thenReturn(UInt64.ONE);
    when(block.getMessage()).thenReturn(message);
    when(message.getBody()).thenReturn(body);
    localChainUpdater.setCurrentSlot(UInt64.ONE);

    final BlockImportResult result =
        successful ? BlockImportResult.successful(block) : BlockImportResult.FAILED_UNKNOWN_PARENT;
    if (canonical) {
      result.markAsCanonical();
    }
    when(forkChoice.onBlock(any(), any(), any(), any()))
        .thenReturn(SafeFuture.completedFuture(result));

    assertThat(safeJoin(importer.importBlock(block))).isSameAs(result);
    if (expectNotification) {
      verify(listener).onOperationsFromBlock(registrations);
      assertThat(pool.size()).isEqualTo(1);
    } else {
      verify(listener, never()).onOperationsFromBlock(any());
      assertThat(pool.size()).isEqualTo(2);
    }
    pool.removeAll(
        schema.getRandaoCommitmentRegistrationsSchema().createFromElements(List.of(other)));
    assertThat(pool.size()).isEqualTo(expectNotification ? 0 : 1);
  }

  @SuppressWarnings("unchecked")
  @Test
  void importBlock_preEip8321DoesNotNotifyRegistrationSubscriber() {
    final VerifiedBlockOperationsListener<SignedRandaoCommitmentRegistration> listener =
        mock(VerifiedBlockOperationsListener.class);
    blockImporter.subscribeToVerifiedBlockRandaoCommitmentRegistrations(listener);
    final SignedBeaconBlock block = otherChainBuilder.generateBlockAtSlot(UInt64.ONE).getBlock();
    localChainUpdater.setCurrentSlot(UInt64.ONE);

    assertThat(safeJoin(blockImporter.importBlock(block)).isBlockOnCanonicalChain()).isTrue();
    verify(listener, never()).onOperationsFromBlock(any());
  }

  private void assertSuccessfulResult(final BlockImportResult result) {
    assertSuccessfulResult(result, true);
  }

  private void assertSuccessfulResult(
      final BlockImportResult result, final boolean shouldSendNotifications) {
    assertThat(result.isSuccessful()).isTrue();
    assertThat(result.getFailureReason()).isNull();
    assertThat(result.getFailureCause()).isEmpty();
    if (shouldSendNotifications) {
      // verify notifications are sent
      verify(receivedBlockEventsChannelPublisher)
          .onBlockImported(result.getBlock(), result.isImportedOptimistically());
    }
  }

  private void assertImportFailed(
      final BlockImportResult result, final BlockImportResult.FailureReason expectedReason) {
    assertThat(result.isSuccessful()).isFalse();
    assertThat(result.getFailureReason()).isEqualTo(expectedReason);
  }

  private void assertWeakSubjectivityWasChecked() {
    SafeFuture<CheckpointState> finalizedCheckpoint =
        recentChainData.getStore().retrieveFinalizedCheckpointAndState();
    assertThat(finalizedCheckpoint).isCompleted();
    UInt64 currentSlot = recentChainData.getCurrentSlot().orElseThrow();
    verify(weakSubjectivityValidator)
        .validateLatestFinalizedCheckpoint(safeJoin(finalizedCheckpoint), currentSlot);
  }
}
