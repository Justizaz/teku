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

package tech.pegasys.teku.spec;

import static org.assertj.core.api.AssertionsForClassTypes.assertThat;
import static org.assertj.core.api.AssertionsForClassTypes.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;

import java.util.List;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.extension.ExtensionContext;
import tech.pegasys.teku.infrastructure.unsigned.UInt64;
import tech.pegasys.teku.spec.config.SpecConfig;
import tech.pegasys.teku.spec.config.SpecConfigAndParent;
import tech.pegasys.teku.spec.config.SpecConfigLoader;
import tech.pegasys.teku.spec.networks.Eth2Network;

@TestSpecContext(allMilestones = true)
class SpecFactoryTest {
  private static final Logger LOG = LogManager.getLogger();
  private SpecMilestone milestone;
  private TestSpecInvocationContextProvider.SpecContext specContext;

  @BeforeEach
  void setup(final TestSpecInvocationContextProvider.SpecContext specContext) {
    this.milestone = specContext.getSpecMilestone();
    this.specContext = specContext;
  }

  @TestTemplate
  void genericFixturesExcludeUnimplementedMilestone() {
    final ExtensionContext context = mock(ExtensionContext.class);
    doReturn(SpecFactoryTest.class).when(context).getRequiredTestClass();
    final List<String> names =
        new TestSpecInvocationContextProvider()
            .provideTestTemplateInvocationContexts(context)
            .map(invocation -> invocation.getDisplayName(1))
            .toList();
    assertThat(names.contains("GLOAS MINIMAL")).isTrue();
    assertThat(names.contains("HEZE MINIMAL")).isTrue();
    assertThat(names.contains("EIP8321 MINIMAL")).isFalse();
    assertThatThrownBy(() -> TestSpecFactory.create(SpecMilestone.EIP8321, Eth2Network.MINIMAL))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("EIP-8321");
  }

  @TestTemplate
  void shouldSetHighestSupportedMilestone() {
    final UInt64 forkEpoch = UInt64.valueOf(1);
    final SpecConfigAndParent<? extends SpecConfig> config =
        SpecConfigLoader.loadConfig(
            specContext.getNetwork().configName(),
            builder -> {
              switch (milestone) {
                case PHASE0 -> LOG.info("PHASE0");
                case ALTAIR -> builder.altairForkEpoch(forkEpoch);
                case BELLATRIX ->
                    builder.altairForkEpoch(UInt64.ZERO).bellatrixForkEpoch(forkEpoch);
                case CAPELLA ->
                    builder
                        .altairForkEpoch(UInt64.ZERO)
                        .bellatrixForkEpoch(UInt64.ZERO)
                        .capellaForkEpoch(forkEpoch);
                case DENEB ->
                    builder
                        .altairForkEpoch(UInt64.ZERO)
                        .bellatrixForkEpoch(UInt64.ZERO)
                        .capellaForkEpoch(UInt64.ZERO)
                        .denebForkEpoch(forkEpoch);
                case ELECTRA ->
                    builder
                        .altairForkEpoch(UInt64.ZERO)
                        .bellatrixForkEpoch(UInt64.ZERO)
                        .capellaForkEpoch(UInt64.ZERO)
                        .denebForkEpoch(UInt64.ZERO)
                        .electraForkEpoch(forkEpoch);
                case FULU ->
                    builder
                        .altairForkEpoch(UInt64.ZERO)
                        .bellatrixForkEpoch(UInt64.ZERO)
                        .capellaForkEpoch(UInt64.ZERO)
                        .denebForkEpoch(UInt64.ZERO)
                        .electraForkEpoch(UInt64.ZERO)
                        .fuluForkEpoch(forkEpoch);
                case GLOAS ->
                    builder
                        .altairForkEpoch(UInt64.ZERO)
                        .bellatrixForkEpoch(UInt64.ZERO)
                        .capellaForkEpoch(UInt64.ZERO)
                        .denebForkEpoch(UInt64.ZERO)
                        .electraForkEpoch(UInt64.ZERO)
                        .fuluForkEpoch(UInt64.ZERO)
                        .gloasForkEpoch(forkEpoch);
                case HEZE ->
                    builder
                        .altairForkEpoch(UInt64.ZERO)
                        .bellatrixForkEpoch(UInt64.ZERO)
                        .capellaForkEpoch(UInt64.ZERO)
                        .denebForkEpoch(UInt64.ZERO)
                        .electraForkEpoch(UInt64.ZERO)
                        .fuluForkEpoch(UInt64.ZERO)
                        .gloasForkEpoch(UInt64.ZERO)
                        .hezeForkEpoch(forkEpoch);
                case EIP8321 ->
                    builder
                        .altairForkEpoch(UInt64.ZERO)
                        .bellatrixForkEpoch(UInt64.ZERO)
                        .capellaForkEpoch(UInt64.ZERO)
                        .denebForkEpoch(UInt64.ZERO)
                        .electraForkEpoch(UInt64.ZERO)
                        .fuluForkEpoch(UInt64.ZERO)
                        .gloasForkEpoch(UInt64.ZERO)
                        .eip8321ForkEpoch(forkEpoch);
                default ->
                    throw new IllegalStateException(
                        "Unhandled fork transition for test "
                            + specContext.getDisplayName()
                            + ": "
                            + milestone);
              }
            });
    final Spec testSpec = SpecFactory.create(config);
    for (SpecMilestone currentMilestone : SpecMilestone.getAllPriorMilestones(milestone)) {
      LOG.info("Previous milestone {}", currentMilestone);
      assertThat(testSpec.getForkSchedule().getFork(currentMilestone).getEpoch())
          .isEqualTo(UInt64.ZERO);
    }
    LOG.info("Highest milestone supported " + milestone);
    assertThat(testSpec.atEpoch(forkEpoch).getMilestone()).isEqualTo(milestone);

    for (SpecMilestone currentMilestone : SpecMilestone.getAllMilestonesFrom(milestone)) {
      if (currentMilestone == milestone) {
        continue;
      }
      LOG.info("Undefined milestone " + currentMilestone);
      assertThatThrownBy(() -> testSpec.getForkSchedule().getFork(currentMilestone))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("not a part of fork schedule");
    }
  }
}
