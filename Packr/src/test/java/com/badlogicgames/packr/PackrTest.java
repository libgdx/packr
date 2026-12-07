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
 */

package com.badlogicgames.packr;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import com.eclipsesource.json.JsonObject;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class PackrTest {

	 @Test void verifyEmptyOrCreateOutputFolderCreated (@TempDir Path tempDirectoryPath) throws IOException {
		  Packr packr = new Packr();
		  Path outputPath = tempDirectoryPath.resolve("output");
		  PackrOutput packrOutput = new PackrOutput(outputPath, outputPath);
		  packr.verifyEmptyOrCreateOutputFolder(packrOutput);
		  assertTrue(Files.exists(outputPath));
	 }

	 @Test void verifyEmptyOrCreateOutputFolderEmpty (@TempDir Path tempDirectoryPath) throws IOException {
		  Packr packr = new Packr();
		  Path outputPath = tempDirectoryPath.resolve("output");
		  Files.createDirectories(outputPath);
		  PackrOutput packrOutput = new PackrOutput(outputPath, outputPath);
		  packr.verifyEmptyOrCreateOutputFolder(packrOutput);
		  assertTrue(Files.exists(outputPath));
		  try (Stream<Path> walk = Files.walk(outputPath, 1)) {
				assertEquals(walk.count(), 1);
		  }
	 }

	 @Test void verifyEmptyOrCreateOutputFolderThrowsNotEmpty (@TempDir Path tempDirectoryPath) throws IOException {
		  Packr packr = new Packr();
		  Path outputPath = tempDirectoryPath.resolve("output");
		  Files.createDirectories(outputPath);
		  Path someFileThatIsInOutputDir = outputPath.resolve("someFile.txt");
		  Files.write(someFileThatIsInOutputDir, "Hello world!".getBytes(StandardCharsets.UTF_8));
		  PackrOutput packrOutput = new PackrOutput(outputPath, outputPath);
		  try {
				packr.verifyEmptyOrCreateOutputFolder(packrOutput);
		  } catch (IOException exception) {
				assertTrue(exception.getMessage().contains("is not empty"));
				return;
		  }
		  fail("Should have thrown a not empty exception");
	 }

	 @Test void verifyEmptyOrCreateOutputFolderThrowsIsFile (@TempDir Path tempDirectoryPath) throws IOException {
		  Packr packr = new Packr();
		  Path outputPath = tempDirectoryPath.resolve("output");
		  Files.write(outputPath, "Hello world!".getBytes(StandardCharsets.UTF_8));
		  PackrOutput packrOutput = new PackrOutput(outputPath, outputPath);
		  try {
				packr.verifyEmptyOrCreateOutputFolder(packrOutput);
		  } catch (IOException exception) {
				assertTrue(exception.getMessage().contains("is not a directory"));
				return;
		  }
		  fail("Should have thrown a not empty exception");
	 }

	 @Test void launcherConfigEscapesStrings () {
		  PackrConfig config = new PackrConfig();
		  config.jrePath = "jre\\with \"quotes\"";
		  config.classpath = List.of("libs/app.jar", "classes");
		  config.mainClass = "com.example.Main";
		  config.vmArgs = List.of("Xmx1G", "-Dpath=C:\\games\\my app");

		  JsonObject json = JsonObject.readFrom(Packr.createLauncherConfig(config));

		  assertEquals("jre\\with \"quotes\"", json.get("jrePath").asString());
		  assertEquals("app.jar", json.get("classPath").asArray().get(0).asString());
		  assertEquals("classes", json.get("classPath").asArray().get(1).asString());
		  assertEquals("com.example.Main", json.get("mainClass").asString());
		  assertEquals("-Xmx1G", json.get("vmArgs").asArray().get(0).asString());
		  assertEquals("-Dpath=C:\\games\\my app", json.get("vmArgs").asArray().get(1).asString());
	 }

	 @Test void launcherConfigWithoutVmArgs () {
		  PackrConfig config = new PackrConfig();
		  config.classpath = List.of("app.jar");
		  config.mainClass = "com.example.Main";

		  JsonObject json = JsonObject.readFrom(Packr.createLauncherConfig(config));

		  assertTrue(json.get("vmArgs").asArray().isEmpty());
		  assertEquals(null, json.get("jrePath"));
	 }

	 @Test void validateRequiresClasspath (@TempDir Path tempDirectoryPath) {
		  PackrConfig config = new PackrConfig(PackrConfig.Platform.Linux64, "jdk.tar.gz", "app", null, "com.example.Main",
			  tempDirectoryPath.resolve("out").toFile());

		  IOException exception = assertThrows(IOException.class, config::validate);
		  assertTrue(exception.getMessage().contains("No class path specified"), exception.getMessage());
	 }
}
