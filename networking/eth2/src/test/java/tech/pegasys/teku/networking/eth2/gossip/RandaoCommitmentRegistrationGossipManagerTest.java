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

package tech.pegasys.teku.networking.eth2.gossip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.libp2p.core.pubsub.ValidationResult;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tech.pegasys.teku.infrastructure.async.SafeFuture;
import tech.pegasys.teku.infrastructure.async.StubAsyncRunner;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.networking.eth2.gossip.encoding.GossipEncoding;
import tech.pegasys.teku.networking.eth2.gossip.topics.OperationProcessor;
import tech.pegasys.teku.networking.p2p.gossip.GossipNetwork;
import tech.pegasys.teku.networking.p2p.gossip.TopicChannel;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.datastructures.operations.SignedRandaoCommitmentRegistration;
import tech.pegasys.teku.spec.datastructures.state.ForkInfo;
import tech.pegasys.teku.spec.util.DataStructureUtil;
import tech.pegasys.teku.statetransition.util.DebugDataDumper;
import tech.pegasys.teku.statetransition.validation.InternalValidationResult;
import tech.pegasys.teku.storage.storageSystem.InMemoryStorageSystemBuilder;
import tech.pegasys.teku.storage.storageSystem.StorageSystem;

class RandaoCommitmentRegistrationGossipManagerTest {
  @SuppressWarnings("unchecked")
  @ParameterizedTest
  @MethodSource("validationResults")
  void inboundRegistrationReachesProcessor(
      final InternalValidationResult processorResult, final ValidationResult expectedResult) {
    final Spec spec = TestSpecFactory.createMinimalGloas();
    final DataStructureUtil data = new DataStructureUtil(spec);
    final StorageSystem storage = InMemoryStorageSystemBuilder.buildDefault(spec);
    storage.chainUpdater().initializeGenesis();
    final GossipNetwork network = mock(GossipNetwork.class);
    final TopicChannel channel = mock(TopicChannel.class);
    doReturn(channel).when(network).subscribe(contains("randao_commitment_registration"), any());
    final StubAsyncRunner asyncRunner = new StubAsyncRunner();
    final SignedRandaoCommitmentRegistration registration =
        data.randomSignedRandaoCommitmentRegistration();
    final OperationProcessor<SignedRandaoCommitmentRegistration> processor =
        mock(OperationProcessor.class);
    when(processor.process(registration, Optional.empty()))
        .thenReturn(SafeFuture.completedFuture(processorResult));
    final RandaoCommitmentRegistrationGossipManager manager =
        new RandaoCommitmentRegistrationGossipManager(
            storage.recentChainData(),
            asyncRunner,
            network,
            GossipEncoding.SSZ_SNAPPY,
            new ForkInfo(spec.fork(UInt64.ZERO), data.randomBytes32()),
            storage.recentChainData().getForkDigest(UInt64.ZERO),
            processor,
            spec.getNetworkingConfig(),
            DebugDataDumper.NOOP);
    manager.subscribe();
    final var handler = manager.getTopicHandler();
    verify(network).subscribe(contains("randao_commitment_registration"), eq(handler));
    final var result =
        handler.handleMessage(
            handler.prepareMessage(
                GossipEncoding.SSZ_SNAPPY.encode(registration), Optional.empty()));
    asyncRunner.executeQueuedActions();
    assertThat(result).isCompletedWithValue(expectedResult);
    verify(processor).process(registration, Optional.empty());
  }

  private static Stream<Arguments> validationResults() {
    return Stream.of(
        Arguments.of(InternalValidationResult.ACCEPT, ValidationResult.Valid),
        Arguments.of(InternalValidationResult.IGNORE, ValidationResult.Ignore),
        Arguments.of(InternalValidationResult.reject("invalid"), ValidationResult.Invalid));
  }

  @Test
  void subscribesAndPublishesEncodedRegistration() {
    final Spec spec = TestSpecFactory.createMinimalGloas();
    final DataStructureUtil data = new DataStructureUtil(spec);
    final StorageSystem storage = InMemoryStorageSystemBuilder.buildDefault(spec);
    storage.chainUpdater().initializeGenesis();
    final GossipNetwork network = mock(GossipNetwork.class);
    final TopicChannel channel = mock(TopicChannel.class);
    when(channel.gossip(any())).thenReturn(SafeFuture.COMPLETE);
    doReturn(channel).when(network).subscribe(contains("randao_commitment_registration"), any());
    final GossipEncoding encoding = GossipEncoding.SSZ_SNAPPY;
    final RandaoCommitmentRegistrationGossipManager manager =
        new RandaoCommitmentRegistrationGossipManager(
            storage.recentChainData(),
            new StubAsyncRunner(),
            network,
            encoding,
            new ForkInfo(spec.fork(UInt64.ZERO), data.randomBytes32()),
            data.randomBytes4(),
            OperationProcessor.noop(),
            spec.getNetworkingConfig(),
            DebugDataDumper.NOOP);
    manager.subscribe();
    final SignedRandaoCommitmentRegistration registration =
        data.randomSignedRandaoCommitmentRegistration();
    manager.publish(registration);
    verify(network).subscribe(contains("randao_commitment_registration"), any());
    verify(channel).gossip(encoding.encode(registration));
  }
}
