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

import com.eclipsesource.json.JsonValue;
import com.lexicalscope.jewel.cli.ArgumentValidationException;
import com.lexicalscope.jewel.cli.CliFactory;
import com.lexicalscope.jewel.cli.ValidationFailure;
import org.apache.commons.compress.archivers.ArchiveException;
import org.apache.commons.compress.compressors.CompressorException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.badlogicgames.packr.ArchiveUtils.extractArchive;

/**
 * Takes a couple of parameters and a JRE and bundles them into a platform specific distributable (zip on Windows and Linux, app bundle on Mac OS X).
 *
 * @author badlogic
 */
public class Packr {

	 private static final String DEFAULT_JRE_PATH = "jre";
	 private PackrConfig config;
	 private Predicate<File> removePlatformLibsFileFilter = f -> false;

	 /**
	  * The main CLI entrance.
	  *
	  * @param args Should conform to {@link PackrCommandLine}
	  */
	 public static void main (String[] args) {
		  try {
				PackrCommandLine commandLine = CliFactory.parseArguments(PackrCommandLine.class, args.length > 0 ? args : new String[] {"-h"});
				if (commandLine.help()) {
					 return;
				}
				new Packr().pack(new PackrConfig(commandLine));
		  } catch (ArgumentValidationException argumentException) {
				for (ValidationFailure failure : argumentException.getValidationFailures()) {
					 System.err.println(failure.getMessage());
				}
				System.exit(-1);
		  } catch (IOException exception) { // includes CompressorException and ArchiveException
				exception.printStackTrace();
				System.exit(-1);
		  }
	 }

	 /**
	  * Reads a classpath resource and loads it into a byte array.
	  *
	  * @param resource the resource to load from the classpath relative to {@link Packr#getClass()}. Use a leading "/" to not load relative to the Packr
	  * 	package "com/badlogicgames/packr"
	  *
	  * @return the byte array containing the contents of the resource
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static byte[] readResource (String resource) throws IOException {
		  try (InputStream inputStream = Packr.class.getResourceAsStream(resource)) {
				if (inputStream == null) {
					 throw new IllegalArgumentException("Couldn't find resource " + resource + " relative to class " + Packr.class.getName());
				}
				return inputStream.readAllBytes();
		  }
	 }

	 /**
	  * Loads a resource relative to this package and replaces the keys in {@code values} with their values.
	  *
	  * @param resource the resource to load from the classpath
	  * @param values the values to replace
	  *
	  * @return the resource content with the keys of {@code values} replaced
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static String readResourceAsString (@SuppressWarnings("SameParameterValue") String resource, Map<String, String> values) throws IOException {
		  String text = new String(readResource(resource), StandardCharsets.UTF_8);
		  for (Map.Entry<String, String> value : values.entrySet()) {
				text = text.replace(value.getKey(), value.getValue());
		  }
		  return text;
	 }

	 /**
	  * Install application-side file filter to specify which (additional) files can be deleted during the removePlatformLibs phase.
	  * <p>
	  * This filter is checked first, before evaluating the "--removelibs" and "--libs" options.
	  *
	  * @param filter file filter for removing libraries
	  *
	  * @return this
	  */
	 @SuppressWarnings("unused") public Packr setRemovePlatformLibsFileFilter (Predicate<File> filter) {
		  removePlatformLibsFileFilter = filter;
		  return this;
	 }

	 /**
	  * Process all inputs from {@code config} and create an output bundle in {@link PackrConfig#outDir}.
	  *
	  * @param config the configuration information for creating an executable and asset bundle
	  *
	  * @throws IOException if an IO error occurs
	  * @throws CompressorException if a compression error occurs
	  * @throws ArchiveException if an archive error occurs
	  */
	 @SuppressWarnings("WeakerAccess") public void pack (PackrConfig config) throws IOException, CompressorException, ArchiveException {
		  config.validate();
		  this.config = config;

		  Path outputDirectory = config.outDir.toPath();
		  PackrOutput output = new PackrOutput(outputDirectory, outputDirectory);
		  verifyEmptyOrCreateOutputFolder(output);
		  output = buildMacBundle(output);
		  copyExecutableAndClasspath(output);
		  writeConfig(output);
		  copyAndMinimizeJRE(output, config);
		  copyResources(output);
		  PackrReduce.removePlatformLibs(output, config, removePlatformLibsFileFilter);

		  System.out.println("Done!");
	 }

	 /**
	  * Verifies that the output directory doesn't exist or is empty. For reproducible builds the output directory needs to be fully created by packr.
	  *
	  * @param output the directory to verify is empty or non existent and then creates {@link PackrOutput#executableFolder()} if needed
	  *
	  * @throws IOException if the output directory is not empty
	  */
	 void verifyEmptyOrCreateOutputFolder (PackrOutput output) throws IOException {
		  Path outputPath = output.executableFolder();
		  if (Files.exists(outputPath)) {
				if (!Files.isDirectory(outputPath)) {
					 System.err.println("Output directory \"" + outputPath + "\" must be a directory.");
					 throw new IOException("Output directory \"" + outputPath + "\" is not a directory.");
				}
				if (!isEmptyDirectory(outputPath)) {
					 System.err.println("Output directory \"" + outputPath + "\" must be empty.");
					 throw new IOException("Output directory \"" + outputPath + "\" is not empty.");
				}
		  }
		  Files.createDirectories(outputPath);
	 }

	 private static boolean isEmptyDirectory (Path directory) throws IOException {
		  try (Stream<Path> entries = Files.list(directory)) {
				return entries.findAny().isEmpty();
		  }
	 }

	 /**
	  * Create a bundle for the macOS platform.
	  *
	  * @param output the output location for the bundle
	  *
	  * @return the output paths for the bundle
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private PackrOutput buildMacBundle (PackrOutput output) throws IOException {
		  if (config.platform != PackrConfig.Platform.MacOS) {
				return output;
		  }

		  String bundleIdentifier = config.bundleIdentifier;
		  if (bundleIdentifier == null) {
				// The main class's package
				int lastDotIndex = config.mainClass.lastIndexOf('.');
				bundleIdentifier = config.mainClass.substring(0, lastDotIndex >= 0 ? lastDotIndex : config.mainClass.length());
		  }
		  Map<String, String> infoPlistValues = Map.of("${executable}", config.executable, "${bundleIdentifier}", bundleIdentifier);

		  Path contents = output.executableFolder().resolve("Contents");
		  Files.createDirectories(contents);
		  Files.writeString(contents.resolve("Info.plist"), readResourceAsString("/Info.plist", infoPlistValues));

		  Path executableFolder = Files.createDirectories(contents.resolve("MacOS"));
		  Path resourcesFolder = Files.createDirectories(contents.resolve("Resources"));

		  if (config.iconResource != null && config.iconResource.exists()) {
				Files.copy(config.iconResource.toPath(), resourcesFolder.resolve("icons.icns"), StandardCopyOption.COPY_ATTRIBUTES);
		  }

		  return new PackrOutput(executableFolder, resourcesFolder);
	 }

	 /**
	  * Copy the packr launcher executable and classpath files into the bundle.
	  *
	  * @param output the directory to copy the executable and classpath entries into
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private void copyExecutableAndClasspath (PackrOutput output) throws IOException {
		  String launcherResource = switch (config.platform) {
				case Windows64 -> "/packr-windows-x64.exe";
				case Linux64 -> "/packr-linux-x64";
				case MacOS -> "/packr-mac";
		  };
		  String extension = config.platform == PackrConfig.Platform.Windows64 ? ".exe" : "";

		  System.out.println("Copying executable ...");
		  Path executable = output.executableFolder().resolve(config.executable + extension);
		  Files.write(executable, readResource(launcherResource));
		  PackrFileUtils.chmodX(executable);

		  System.out.println("Copying classpath(s) ...");
		  for (String classpathEntry : config.classpath) {
				Path source = Path.of(classpathEntry);
				Path target = output.resourcesFolder().resolve(source.getFileName());
				if (Files.isRegularFile(source)) {
					 Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
				} else if (Files.isDirectory(source)) {
					 PackrFileUtils.copyDirectory(source, target);
				} else {
					 System.err.println("Warning! Classpath not found: " + source);
				}
		  }
	 }

	 /**
	  * Writes a configuration file for the Packr launcher.
	  *
	  * @param output the location to write the configuration file
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private void writeConfig (PackrOutput output) throws IOException {
		  Files.writeString(output.resourcesFolder().resolve(config.executable + ".json"), createLauncherConfig(config));
	 }

	 /**
	  * Creates the JSON configuration file content for the Packr launcher.
	  *
	  * @param config the packr configuration
	  *
	  * @return the JSON text
	  */
	 static String createLauncherConfig (PackrConfig config) {
		  StringBuilder builder = new StringBuilder("{\n");
		  if (config.jrePath != null) {
				builder.append("  \"jrePath\": ").append(jsonString(config.jrePath)).append(",\n");
		  }

		  builder.append("  \"classPath\": [\n");
		  builder.append(config.classpath.stream()
			  .map(classpathEntry -> "    " + jsonString(Path.of(classpathEntry).getFileName().toString()))
			  .collect(Collectors.joining(",\n")));
		  builder.append("\n  ],\n");

		  builder.append("  \"mainClass\": ").append(jsonString(config.mainClass)).append(",\n");
		  builder.append("  \"useZgcIfSupportedOs\": ").append(config.useZgcIfSupportedOs).append(",\n");

		  List<String> vmArgs = config.vmArgs != null ? config.vmArgs : List.of();
		  builder.append("  \"vmArgs\": [\n");
		  // The launcher passes the arguments to the JVM as they are, so they need their leading dash
		  for (int i = 0; i < vmArgs.size(); i++) {
				String vmArg = vmArgs.get(i);
				builder.append("    ").append(jsonString(vmArg.startsWith("-") ? vmArg : "-" + vmArg));
				builder.append(i < vmArgs.size() - 1 ? ",\n" : "\n");
		  }
		  builder.append("  ]\n");
		  builder.append("}");
		  return builder.toString();
	 }

	 /**
	  * @return {@code value} as a quoted and escaped JSON string
	  */
	 private static String jsonString (String value) {
		  return JsonValue.valueOf(value).toString();
	 }

	 /**
	  * Acquires the JDK specified and unpacks it if it's not a directory into a new temporary directory. The new temporary directory for the JDK is minimized.
	  *
	  * @param output the output for the minimized JDK
	  * @param config the packr config for locating the JDK
	  *
	  * @throws IOException if an IO error occurs
	  * @throws CompressorException if a compression error occurs
	  * @throws ArchiveException if an archive error occurs
	  */
	 private void copyAndMinimizeJRE (PackrOutput output, PackrConfig config) throws IOException, CompressorException, ArchiveException {
		  boolean extractToCache = config.cacheJre != null;
		  boolean skipExtractToCache = false;

		  // check if JRE extraction (and minimize) can be skipped
		  if (extractToCache && config.cacheJre.exists()) {
				if (!config.cacheJre.isDirectory()) {
					 throw new IOException(config.cacheJre + " must be a directory");
				}
				skipExtractToCache = !isEmptyDirectory(config.cacheJre.toPath());
		  }

		  // path to extract JRE to (cache, or target folder)
		  Path jreStoragePath = extractToCache ? config.cacheJre.toPath() : output.resourcesFolder();
		  String jrePath = config.jrePath != null ? config.jrePath : DEFAULT_JRE_PATH;

		  if (skipExtractToCache) {
				System.out.println("Using cached JRE in '" + config.cacheJre + "' ...");
		  } else {
				// path to extract JRE from (folder, zip or remote)
				boolean fetchFromRemote = config.jdk.startsWith("http://") || config.jdk.startsWith("https://");
				Path jdkFile = fetchFromRemote ? jreStoragePath.resolve("jdk.zip") : Path.of(config.jdk);

				if (fetchFromRemote) {
					 System.out.println("Downloading JDK from '" + config.jdk + "' ...");
					 Files.createDirectories(jreStoragePath);
					 try (InputStream remote = URI.create(config.jdk).toURL().openStream()) {
						  Files.copy(remote, jdkFile, StandardCopyOption.REPLACE_EXISTING);
					 }
				}

				// unpack JDK zip (or copy if it's a folder)
				System.out.println("Unpacking JRE ...");
				Path tmp = jreStoragePath.resolve("tmp");
				if (Files.exists(tmp)) {
					 PackrFileUtils.deleteDirectory(tmp);
				}
				Files.createDirectories(tmp);

				if (Files.isDirectory(jdkFile)) {
					 PackrFileUtils.copyDirectory(jdkFile, tmp);
				} else {
					 extractArchive(jdkFile, tmp);
				}

				Path jre = findJvmDynamicLibraryBaseDirectory(tmp)
					 .orElseThrow(() -> new IOException("Couldn't find JRE in JDK, see '" + tmp.toAbsolutePath() + "'"));

				// Java 9+ JDKs are minimized with jlink while copying them, everything else is copied and then minimized
				Path jreTarget = jreStoragePath.resolve(jrePath);
				boolean createdJreWithJlink = PackrJlink.createJre(config, jre, jreTarget);
				if (!createdJreWithJlink) {
					 PackrFileUtils.copyDirectory(jre, jreTarget);
				}
				PackrFileUtils.deleteDirectory(tmp);

				if (fetchFromRemote) {
					 Files.deleteIfExists(jdkFile);
				}

				if (!createdJreWithJlink) {
					 PackrReduce.minimizeJre(jreStoragePath, config);
				}
		  }

		  if (extractToCache) {
				// if cache is used, copy again here; if the JRE is cached already,
				// this is the only copy done (and everything above is skipped)
				PackrFileUtils.copyDirectory(jreStoragePath, output.resourcesFolder());
		  }

		  // Executables in bin and lib, e.g. bin/java or lib/jspawnhelper, may have lost their executable flag, e.g. when extracted from a Zip archive
		  try (Stream<Path> paths = Files.walk(output.resourcesFolder().resolve(jrePath))) {
				for (Path file : (Iterable<Path>)paths.filter(path -> !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))::iterator) {
					 String parentFilename = file.getParent().getFileName().toString();
					 String filename = file.getFileName().toString();
					 int extensionStart = filename.lastIndexOf('.');
					 String extension = extensionStart < 0 ? "" : filename.substring(extensionStart + 1);

					 boolean isInBinOrLibDirectory = parentFilename.equalsIgnoreCase("bin") || parentFilename.equalsIgnoreCase("lib");
					 boolean isExecutableFile = extension.isBlank() || extension.equalsIgnoreCase("exe");
					 if (isInBinOrLibDirectory && isExecutableFile) {
						  PackrFileUtils.chmodX(file);
					 }
				}
		  }
	 }

	 /**
	  * Searches {@code directoryToSearch} for the JVM shared library (jvm.dll, libjvm.so, or libjvm.dylib) and returns the root directory holding the bin and
	  * lib directories.
	  *
	  * @param directoryToSearch the directory to search for the base directory containing the JVM shared library and bin and lib directories
	  *
	  * @return the base directory containing the JVM files that Packr Launcher uses to create a JVM for the application
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static Optional<Path> findJvmDynamicLibraryBaseDirectory (Path directoryToSearch) throws IOException {
		  Optional<Path> jvmSharedLibrary;
		  try (Stream<Path> paths = Files.walk(directoryToSearch)) {
				jvmSharedLibrary = paths.filter(path -> !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)).filter(path -> {
					 String filename = path.getFileName().toString();
					 return filename.equalsIgnoreCase("jvm.dll") || filename.startsWith("libjvm");
				}).findFirst();
		  }
		  if (jvmSharedLibrary.isEmpty()) {
				return Optional.empty();
		  }

		  // Walks up from the shared library to the first "lib" or "bin" directory, whose parent is the JVM base directory
		  for (Path parent = jvmSharedLibrary.get().getParent(); parent != null && !Files.isSameFile(directoryToSearch, parent); parent = parent.getParent()) {
				String parentName = parent.getFileName().toString();
				if (parentName.equalsIgnoreCase("lib") || parentName.equalsIgnoreCase("bin")) {
					 return Optional.of(parent.getParent());
				}
		  }
		  return Optional.empty();
	 }

	 /**
	  * Copies the specified bundle resources into the bundle.
	  *
	  * @param output the resource output folder to copy into
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private void copyResources (PackrOutput output) throws IOException {
		  if (config.resources == null) {
				return;
		  }
		  System.out.println("Copying resources ...");

		  for (File resource : config.resources) {
				Path source = resource.toPath();
				if (!Files.exists(source)) {
					 throw new IOException("Resource '" + source.toAbsolutePath() + "' doesn't exist");
				}
				Path target = output.resourcesFolder().resolve(source.getFileName());
				if (Files.isRegularFile(source)) {
					 Files.copy(source, target, StandardCopyOption.COPY_ATTRIBUTES);
				} else if (Files.isDirectory(source)) {
					 Files.createDirectories(target);
					 PackrFileUtils.copyDirectory(source, target);
				}
		  }
	 }
}
