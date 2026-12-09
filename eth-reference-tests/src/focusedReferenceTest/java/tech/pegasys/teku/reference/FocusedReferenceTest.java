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

package tech.pegasys.teku.reference;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import tech.pegasys.teku.ethtests.finder.TestDefinition;

public class FocusedReferenceTest extends Eth2ReferenceTestCase {
  @Test
  void runFixture() throws Throwable {
    final String fixture = System.getProperty("teku.focused.fixture", "");
    final String[] parts = fixture.split("/", -1);
    assertTrue(
        parts.length == 6
            && parts[4].equals("pyspec_tests")
            && Arrays.stream(parts)
                .allMatch(part -> !part.isBlank() && !part.equals("..") && !part.equals(".")),
        "Expected <config>/<fork>/<runner>/<handler>/pyspec_tests/<case>");
    final TestDefinition definition =
        new TestDefinition(
            parts[1],
            parts[0],
            parts[2] + "/" + parts[3],
            parts[5],
            String.join("/", parts[2], parts[3], parts[4], parts[5]));
    assertTrue(
        Files.isDirectory(definition.getTestDirectory()),
        "Fixture directory does not exist: " + fixture);
    System.out.println("Executing fixture: " + fixture);
    runReferenceTest(definition);
  }
}