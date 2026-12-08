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

package tech.pegasys.teku.networking.eth2;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.infrastructure.async.StubAsyncRunner;
import tech.pegasys.teku.infrastructure.metrics.StubMetricsSystem;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.networking.eth2.gossip.encoding.GossipEncoding;
import tech.pegasys.teku.networking.eth2.gossip.forks.GossipForkManager;
import tech.pegasys.teku.networking.eth2.gossip.topics.OperationProcessor;
import tech.pegasys.teku.networking.p2p.discovery.DiscoveryNetwork;
import tech.pegasys.teku.networking.p2p.gossip.TopicChannel;
import tech.pegasys.teku.spec.Spec;
import tech.pegasys.teku.spec.TestSpecFactory;
import tech.pegasys.teku.spec.config.SpecConfigLoader;
import tech.pegasys.teku.statetransition.datacolumns.log.gossip.DasGossipLogger;
import tech.pegasys.teku.statetransition.util.DebugDataDumper;
import tech.pegasys.teku.storage.client.CombinedChainDataClient;
import tech.pegasys.teku.storage.storageSystem.InMemoryStorageSystemBuilder;
import tech.pegasys.teku.storage.storageSystem.StorageSystem;

class ForkScheduleSubscriptionTest {
  private static final UInt64 FORK_EPOCH = UInt64.valueOf(10);

  @Test
  void registrationTopicStartsTwoEpochsBeforeEip8321() throws Exception {
    final Spec spec = TestSpecFactory.createMinimalWithEip8321ForkEpoch(FORK_EPOCH);
    final DiscoveryNetwork<?> network = mock(DiscoveryNetwork.class);
    final GossipForkManager manager = createManager(spec, network);
    final TopicChannel gloasBlockChannel = mock(TopicChannel.class);
    final TopicChannel eipBlockChannel = mock(TopicChannel.class);
    final TopicChannel registrationChannel = mock(TopicChannel.class);
    doReturn(gloasBlockChannel, eipBlockChannel)
        .when(network)
        .subscribe(contains("beacon_block"), any());
    doReturn(registrationChannel)
        .when(network)
        .subscribe(contains("randao_commitment_registration"), any());

    manager.configureGossipForEpoch(UInt64.valueOf(7));
    verify(network, never()).subscribe(contains("randao_commitment_registration"), any());
    manager.configureGossipForEpoch(UInt64.valueOf(8));
    verify(network).subscribe(contains("randao_commitment_registration"), any());
    manager.configureGossipForEpoch(FORK_EPOCH);
    verify(gloasBlockChannel, never()).close();
    manager.configureGossipForEpoch(FORK_EPOCH.plus(1));
    verify(gloasBlockChannel, never()).close();
    manager.configureGossipForEpoch(FORK_EPOCH.plus(2));
    verify(gloasBlockChannel).close();
    verify(eipBlockChannel, never()).close();
    verify(registrationChannel, never()).close();
    verify(network).subscribe(contains("randao_commitment_registration"), any());
    manager.stopGossip();
    verify(eipBlockChannel).close();
    verify(registrationChannel).close();
  }

  @Test
  void gloasAndHezeNeverSubscribeToRegistrationTopic() throws Exception {
    for (final Spec spec :
        new Spec[] {
          TestSpecFactory.createMinimalGloas(),
          TestSpecFactory.createMinimalWithHezeForkEpoch(FORK_EPOCH)
        }) {
      final DiscoveryNetwork<?> network = mock(DiscoveryNetwork.class);
      final GossipForkManager manager = createManager(spec, network);
      manager.configureGossipForEpoch(UInt64.valueOf(7));
      manager.configureGossipForEpoch(UInt64.valueOf(8));
      manager.configureGossipForEpoch(FORK_EPOCH);
      manager.configureGossipForEpoch(FORK_EPOCH.plus(2));
      verify(network, never()).subscribe(contains("randao_commitment_registration"), any());
      manager.stopGossip();
    }
  }

  @Test
  void hezeAndEip8321CannotBothBeScheduled() {
    assertThatThrownBy(
            () ->
                SpecConfigLoader.loadConfig(
                    "minimal", b -> b.hezeForkEpoch(FORK_EPOCH).eip8321ForkEpoch(FORK_EPOCH)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("Heze and EIP-8321 cannot both be enabled");
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private GossipForkManager createManager(final Spec spec, final DiscoveryNetwork<?> network)
      throws Exception {
    final StorageSystem storage = InMemoryStorageSystemBuilder.buildDefault(spec);
    storage.chainUpdater().initializeGenesis();
    final CombinedChainDataClient chainData = mock(CombinedChainDataClient.class);
    when(chainData.getRecentChainData()).thenReturn(storage.recentChainData());
    doReturn(mock(TopicChannel.class)).when(network).subscribe(any(), any());
    final Eth2P2PNetworkBuilder builder = Eth2P2PNetworkBuilder.create();
    builder.spec = spec;
    builder.combinedChainDataClient = chainData;
    builder.config = mock(P2PConfig.class);
    builder.asyncRunner = new StubAsyncRunner();
    builder.metricsSystem = new StubMetricsSystem();
    builder.debugDataDumper = DebugDataDumper.NOOP;
    final OperationProcessor noop = OperationProcessor.NOOP;
    builder.gossipedBlockProcessor = noop;
    builder.gossipedBlobSidecarProcessor = noop;
    builder.gossipedAttestationConsumer = noop;
    builder.gossipedAggregateProcessor = noop;
    builder.gossipedAttesterSlashingConsumer = noop;
    builder.gossipedProposerSlashingConsumer = noop;
    builder.gossipedVoluntaryExitConsumer = noop;
    builder.gossipedSignedContributionAndProofProcessor = noop;
    builder.gossipedSyncCommitteeMessageProcessor = noop;
    builder.gossipedSignedBlsToExecutionChangeProcessor = noop;
    builder.dataColumnSidecarOperationProcessor = noop;
    builder.executionProofOperationProcessor = noop;
    builder.executionPayloadProcessor = noop;
    builder.payloadAttestationMessageProcessor = noop;
    builder.executionPayloadBidProcessor = noop;
    builder.proposerPreferencesProcessor = noop;
    builder.randaoRegistrationProcessor = noop;
    builder.isSuperNodeSupplier(() -> false);
    builder.gossipDasLogger(DasGossipLogger.NOOP);
    final Method method =
        Eth2P2PNetworkBuilder.class.getDeclaredMethod(
            "buildGossipForkManager", GossipEncoding.class, DiscoveryNetwork.class);
    method.setAccessible(true);
    final GossipForkManager manager =
        (GossipForkManager) method.invoke(builder, GossipEncoding.SSZ_SNAPPY, network);
    manager.onOptimisticHeadChanged(false);
    return manager;
  }
}
