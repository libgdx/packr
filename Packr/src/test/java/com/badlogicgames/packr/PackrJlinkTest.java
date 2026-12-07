/*
 * Copyright 2020 See AUTHORS file
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package com.badlogicgames.packr;

import com.badlogicgames.packr.PackrJlink.JavaRelease;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PackrJlinkTest {

	 @Test void parsesReleaseFiles () {
		  assertEquals(Optional.of(new JavaRelease(8, Set.of())), JavaRelease.parse(List.of("JAVA_VERSION=\"1.8.0_332\"", "OS_NAME=\"Linux\"")));
		  assertEquals(Optional.of(new JavaRelease(21, Set.of("java.base", "java.desktop"))),
			  JavaRelease.parse(List.of("JAVA_VERSION=\"21.0.5\"", "JAVA_VERSION_DATE=\"2024-10-15\"", "MODULES=\"java.base java.desktop\"")));
		  assertEquals(25, JavaRelease.parse(List.of("JAVA_VERSION=\"25\"")).orElseThrow().featureVersion());
		  assertEquals(Optional.empty(), JavaRelease.parse(List.of("OS_NAME=\"Linux\"")));
	 }

	 @Test void resolvesModulesForSoftProfile () throws Exception {
		  PackrConfig config = configForPackrClasses("soft");
		  config.addModules = List.of("java.sql");
		  // Pretends the JDK has no jdk.crypto.ec, like Java 22+
		  JavaRelease javaRelease = new JavaRelease(25, Set.of("java.base", "java.logging", "java.sql", "jdk.zipfs", "jdk.unsupported"));

		  List<String> modules = PackrJlink.resolveModules(config, javaRelease);

		  assertTrue(modules.contains("java.base"), modules::toString);
		  assertTrue(modules.contains("jdk.zipfs"), "soft profile extra modules are added: " + modules);
		  assertFalse(modules.contains("jdk.crypto.ec"), "modules the JDK doesn't have are dropped: " + modules);
		  assertTrue(modules.contains("java.sql"), "addModules are added: " + modules);
	 }

	 @Test void resolvesModulesForHardProfile () throws Exception {
		  PackrConfig config = configForPackrClasses("hard");
		  JavaRelease javaRelease = new JavaRelease(25, Set.of("java.base", "java.logging", "java.sql", "jdk.zipfs", "jdk.unsupported"));

		  List<String> modules = PackrJlink.resolveModules(config, javaRelease);

		  assertTrue(modules.contains("java.base"), modules::toString);
		  assertFalse(modules.contains("jdk.zipfs"), "hard profile only has the modules jdeps finds: " + modules);
	 }

	 @Test void onlyHandlesJlinkProfiles () throws Exception {
		  PackrConfig config = configForPackrClasses("path/to/custom-profile.json");
		  assertFalse(PackrJlink.createJre(config, Path.of(System.getProperty("java.home")), Path.of("unused")));
	 }

	 /**
	  * Creates a JRE from the JDK running the tests, which is always for the current platform.
	  */
	 @Test void createsJreFromCurrentJdk (@TempDir Path tempDir) throws Exception {
		  PackrConfig config = configForPackrClasses("hard");
		  Path jreOutput = tempDir.resolve("jre");

		  assertTrue(PackrJlink.createJre(config, Path.of(System.getProperty("java.home")), jreOutput));

		  JavaRelease jreRelease = JavaRelease.read(jreOutput).orElseThrow();
		  assertEquals(Runtime.version().feature(), jreRelease.featureVersion());
		  assertTrue(jreRelease.modules().contains("java.base"), jreRelease::toString);
		  assertFalse(jreRelease.modules().contains("jdk.compiler"), "only modules jdeps finds are included: " + jreRelease);
		  assertFalse(Files.exists(jreOutput.resolve("jmods")));
		  assertFalse(Files.exists(jreOutput.resolve("include")));
		  assertTrue(Files.exists(jreOutput.resolve("bin").resolve(config.platform == PackrConfig.Platform.Windows64 ? "java.exe" : "java")));
	 }

	 /**
	  * A config whose classpath is Packr's own compiled classes.
	  */
	 private static PackrConfig configForPackrClasses (String minimizeJre) throws Exception {
		  PackrConfig config = new PackrConfig();
		  config.platform = PackrConfig.Platform.current();
		  config.minimizeJre = minimizeJre;
		  config.verbose = true;
		  config.classpath = List.of(Path.of(PackrJlink.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
		  return config;
	 }
}
