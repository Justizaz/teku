/*
 * Copyright Consensys Software Inc., 2026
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

package tech.pegasys.teku.spec.logic.versions.gloas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.apache.tuweni.bytes.Bytes;
import org.apache.tuweni.bytes.Bytes32;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.infrastructure.crypto.Hash;
import tech.pegasys.teku.spec.SpecMilestone;
import tech.pegasys.teku.spec.config.SpecConfigGloas;

class GloasSha2FeatureForkTest {

    @Test
    void shouldExposeGloasBaseMilestoneAndUseSha256() {
        final SpecConfigGloas config = mock(SpecConfigGloas.class);
        final GloasSha2FeatureFork featureFork = new GloasSha2FeatureFork(config);

        final Bytes input = Bytes.fromHexString("0x1234");
        final Bytes32 expected = Hash.sha256(input);

        assertThat(featureFork.getBaseMilestone()).isEqualTo(SpecMilestone.GLOAS);
        assertThat(featureFork.getConfig()).isSameAs(config);
        assertThat(featureFork.hash(input)).isEqualTo(expected);
    }
}