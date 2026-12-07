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

package tech.pegasys.teku.reference.common.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tech.pegasys.teku.ethtests.finder.TestDefinition;
import tech.pegasys.teku.reference.TestExecutor;

class Eip8321OperationsExecutorTest {
  @TempDir Path directory;

  @Test
  void registersBothOperationHandlers() {
    assertThat(OperationsTestExecutor.OPERATIONS_TEST_TYPES)
        .containsKeys("operations/randao", "operations/randao_commitment_registration");
    assertThat(OperationsTestExecutor.OPERATIONS_TEST_TYPES.get("operations/randao"))
        .isNotSameAs(TestExecutor.IGNORE_TESTS);
    assertThat(
            OperationsTestExecutor.OPERATIONS_TEST_TYPES.get(
                "operations/randao_commitment_registration"))
        .isNotSameAs(TestExecutor.IGNORE_TESTS);
  }

  @Test
  void rejectsManifestOnlyRandaoCases() {
    final TestDefinition definition = mock(TestDefinition.class);
    when(definition.getTestDirectory()).thenReturn(directory);
    final TestExecutor executor =
        OperationsTestExecutor.OPERATIONS_TEST_TYPES.get("operations/randao");
    assertThatThrownBy(() -> executor.runTest(definition))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("no pre-state");
  }
}
