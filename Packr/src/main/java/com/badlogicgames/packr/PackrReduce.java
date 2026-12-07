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

import com.eclipsesource.json.JsonObject;
import com.eclipsesource.json.JsonValue;
import org.apache.commons.compress.archivers.ArchiveException;
import org.apache.commons.compress.compressors.CompressorException;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.badlogicgames.packr.ArchiveUtils.ArchiveType.ZIP;

/**
 * Functions to reduce package size for both classpath JARs, and the bundled JRE.
 */
final class PackrReduce {

	 private PackrReduce () {
	 }

	 /**
	  * Tries to shrink the size of the JRE by deleting unused files and possibly removing items from the included jars of the JRE.
	  *
	  * @param output the directory to save the minimized JRE into
	  * @param config the options for minimizing the JRE
	  *
	  * @throws IOException if an IO error occurs
	  * @throws ArchiveException if an archive error occurs
	  * @throws CompressorException if a compression error occurs
	  */
	 static void minimizeJre (Path output, PackrConfig config) throws IOException, CompressorException, ArchiveException {
		  if (config.minimizeJre == null) {
				return;
		  }

		  System.out.println("Minimizing JRE ...");

		  JsonObject minimizeJson = readMinimizeProfile(config);
		  if (minimizeJson == null) {
				return;
		  }
		  if (config.verbose) {
				System.out.println("  # Removing files and directories in profile '" + config.minimizeJre + "' ...");
		  }

		  for (JsonValue reduce : minimizeJson.get("reduce").asArray()) {
				String path = reduce.asObject().get("archive").asString();
				Path file = output.resolve(path);

				if (!Files.exists(file)) {
					 if (config.verbose) {
						  System.out.println("  # No file or directory '" + file + "' found, skipping");
					 }
					 continue;
				}

				boolean needsUnpack = !Files.isDirectory(file);
				Path fileNoExt = needsUnpack ? output.resolve(path.contains(".") ? path.substring(0, path.lastIndexOf('.')) : path) : file;

				if (needsUnpack) {
					 if (config.verbose) {
						  System.out.println("  # Unpacking '" + file + "' ...");
					 }
					 ArchiveUtils.extractArchive(file, fileNoExt);
				}

				for (JsonValue remove : reduce.asObject().get("paths").asArray()) {
					 Path removeFile = fileNoExt.resolve(remove.asString());
					 if (Files.isDirectory(removeFile)) {
						  PackrFileUtils.deleteDirectory(removeFile);
					 } else if (Files.exists(removeFile)) {
						  Files.deleteIfExists(removeFile);
					 } else if (config.verbose) {
						  System.out.println("  # No file or directory '" + removeFile + "' found");
					 }
				}

				if (needsUnpack) {
					 if (config.verbose) {
						  System.out.println("  # Repacking '" + file + "' ...");
					 }
					 createZipFileFromDirectory(config, file, fileNoExt);
				}
		  }

		  for (JsonValue remove : minimizeJson.get("remove").asArray()) {
				String platform = remove.asObject().get("platform").asString();
				if (!matchPlatformString(platform, config)) {
					 continue;
				}
				for (JsonValue removeFile : remove.asObject().get("paths").asArray()) {
					 removeFileWildcard(output, removeFile.asString(), config);
				}
		  }
	 }

	 /**
	  * Creates a new zip file {@code zipFileOutput} from the directory {@code directoryToZipAndThenDelete}. After the Zip file is successfully created, {@code
	  * directoryToZipAndThenDelete} is deleted.
	  *
	  * @param config configuration information
	  * @param zipFileOutput the Zip file to create
	  * @param directoryToZipAndThenDelete the contents to put into the created Zip file
	  *
	  * @throws IOException if an IO error occurs
	  * @throws ArchiveException if an archive error occurs
	  */
	 private static void createZipFileFromDirectory (PackrConfig config, Path zipFileOutput, Path directoryToZipAndThenDelete)
		 throws IOException, ArchiveException {
		  long beforeLength = Files.exists(zipFileOutput) ? Files.size(zipFileOutput) : 0;
		  Files.deleteIfExists(zipFileOutput);

		  ArchiveUtils.createArchive(ZIP, directoryToZipAndThenDelete, zipFileOutput);
		  PackrFileUtils.deleteDirectory(directoryToZipAndThenDelete);

		  if (config.verbose) {
				System.out.println("  # " + beforeLength / 1024 + " kb -> " + Files.size(zipFileOutput) / 1024 + " kb");
		  }
	 }

	 /**
	  * Checks {@code platform} matches what is specified in the {@code config}.
	  *
	  * @param platform the platform to check against {@code config}
	  * @param config check if the platform is in this config
	  *
	  * @return true if {@code platform} is "*" or part of the config's platform, e.g. "windows" for "windows64"
	  */
	 private static boolean matchPlatformString (String platform, PackrConfig config) {
		  return "*".equals(platform) || config.platform.desc.contains(platform);
	 }

	 /**
	  * Deletes the path named {@code removeFileWildcard} in directory {@code output}, or if {@code removeFileWildcard} contains a *, it deletes the paths in
	  * the directory before the * that end with the part after it.
	  *
	  * @param output the directory to look for {@code removeFileWildcard} named paths in and delete them
	  * @param removeFileWildcard either the exact name of a sub-path in {@code output} to delete, or a pattern like "jre/bin/*.exe"
	  * @param config the packr config
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static void removeFileWildcard (Path output, String removeFileWildcard, PackrConfig config) throws IOException {
		  int wildcardIndex = removeFileWildcard.indexOf('*');
		  if (wildcardIndex < 0) {
				removeFile(output.resolve(removeFileWildcard), config);
				return;
		  }

		  // "jre/bin/*.exe" is the directory "jre/bin" and the suffix ".exe"
		  Path directory = output.resolve(removeFileWildcard.substring(0, wildcardIndex - 1));
		  String suffix = removeFileWildcard.substring(wildcardIndex + 1);
		  if (!Files.isDirectory(directory)) {
				if (config.verbose) {
					 System.out.println("  # No matching files found in '" + removeFileWildcard + "'");
				}
				return;
		  }
		  List<Path> matchingFiles;
		  try (Stream<Path> files = Files.list(directory)) {
				matchingFiles = files.filter(file -> suffix.isEmpty() || file.getFileName().toString().endsWith(suffix)).toList();
		  }
		  for (Path file : matchingFiles) {
				removeFile(file, config);
		  }
	 }

	 /**
	  * Deletes the file or directory {@code file}.
	  *
	  * @param file the file or directory to delete
	  * @param config packr configuration
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static void removeFile (Path file, PackrConfig config) throws IOException {
		  if (!Files.exists(file)) {
				if (config.verbose) {
					 System.out.println("  # No file or directory '" + file + "' found");
				}
				return;
		  }

		  if (config.verbose) {
				System.out.println("  # Removing '" + file + "'");
		  }

		  if (Files.isDirectory(file)) {
				PackrFileUtils.deleteDirectory(file);
		  } else {
				Files.deleteIfExists(file);
		  }
	 }

	 /**
	  * Loads the minimize configuration from {@link PackrConfig#minimizeJre} in {@code config}: either a file path, or the name of a profile that comes with
	  * packr.
	  *
	  * @param config the config to find the minimize configuration for and load
	  *
	  * @return the minimize config in JSON format, or null if it doesn't exist
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static JsonObject readMinimizeProfile (PackrConfig config) throws IOException {
		  JsonObject json = null;

		  Path profileFile = Path.of(config.minimizeJre);
		  if (Files.exists(profileFile)) {
				json = JsonObject.readFrom(Files.readString(profileFile));
		  } else {
				try (InputStream in = Packr.class.getResourceAsStream("/minimize/" + config.minimizeJre)) {
					 if (in != null) {
						  try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
								json = JsonObject.readFrom(reader);
						  }
					 }
				}
		  }

		  if (json == null && config.verbose) {
				System.out.println("  # No minimize profile '" + config.minimizeJre + "' found");
		  }
		  return json;
	 }

	 /**
	  * Native library file extensions of each platform. Their ".git" and ".sha1" companion files are removed together with them.
	  */
	 private static List<String> nativeLibraryExtensions (PackrConfig.Platform platform) {
		  return switch (platform) {
				case Windows64 -> List.of(".dll");
				case Linux64 -> List.of(".so");
				case MacOS -> List.of(".dylib");
		  };
	 }

	 /**
	  * Remove any dynamic libraries that don't match {@link PackrConfig#platform}.
	  *
	  * @param output the output configuration
	  * @param config the packr configuration
	  * @param removePlatformLibsFileFilter addition files to remove if they match
	  *
	  * @throws IOException if an IO error occurs
	  * @throws ArchiveException if an archive error occurs
	  * @throws CompressorException if a compression error occurs
	  */
	 static void removePlatformLibs (PackrOutput output, PackrConfig config, Predicate<File> removePlatformLibsFileFilter)
		 throws IOException, CompressorException, ArchiveException {
		  if (config.removePlatformLibs == null || config.removePlatformLibs.isEmpty()) {
				return;
		  }

		  boolean extractLibs = config.platformLibsOutDir != null;
		  Path libsOutputDir = null;
		  if (extractLibs) {
				// Kept as File so that an absolute --libs path is appended to the output folder, as packr always did
				libsOutputDir = new File(output.executableFolder().toFile(), config.platformLibsOutDir.getPath()).toPath();
				Files.createDirectories(libsOutputDir);
		  }

		  System.out.println("Removing foreign platform libs ...");

		  // The libraries of the other platforms, e.g. .dll and .dylib on Linux, and their .git and .sha1 files
		  String libExtension = nativeLibraryExtensions(config.platform).get(0);
		  List<String> extensionsToRemove = Stream.of(PackrConfig.Platform.values())
			  .filter(platform -> platform != config.platform)
			  .flatMap(platform -> nativeLibraryExtensions(platform).stream())
			  .flatMap(extension -> Stream.of(extension, extension + ".git", extension + ".sha1"))
			  .toList();

		  // let's remove any shared libs not used on the platform, e.g. libGDX/LWJGL natives
		  for (String classpath : config.removePlatformLibs) {
				Path jar = output.resourcesFolder().resolve(Path.of(classpath).getFileName());
				boolean isDirectory = Files.isDirectory(jar);
				Path jarDir = isDirectory ? jar : output.resourcesFolder().resolve(jar.getFileName() + ".tmp");

				if (config.verbose) {
					 System.out.println(isDirectory ? "  # JAR '" + jar.getFileName() + "' is a directory" : "  # Unpacking '" + jar.getFileName() + "' ...");
				}
				if (!isDirectory) {
					 ArchiveUtils.extractArchive(jar, jarDir);
				}

				List<Path> files;
				try (Stream<Path> fileStream = Files.list(jarDir)) {
					 files = fileStream.toList();
				}
				for (Path file : files) {
					 String filename = file.getFileName().toString();
					 if (removePlatformLibsFileFilter.test(file.toFile())) {
						  if (config.verbose) {
								System.out.println("  # Removing '" + file + "' (filtered)");
						  }
						  Files.deleteIfExists(file);
					 } else if (extensionsToRemove.stream().anyMatch(filename::endsWith)) {
						  if (config.verbose) {
								System.out.println("  # Removing '" + file + "'");
						  }
						  Files.deleteIfExists(file);
					 } else if (extractLibs && filename.endsWith(libExtension)) {
						  if (config.verbose) {
								System.out.println("  # Extracting '" + file + "'");
						  }
						  Files.copy(file, libsOutputDir.resolve(filename), StandardCopyOption.COPY_ATTRIBUTES);
						  Files.deleteIfExists(file);
					 }
				}

				if (!isDirectory) {
					 if (config.verbose) {
						  System.out.println("  # Repacking '" + jar.getFileName() + "' ...");
					 }
					 createZipFileFromDirectory(config, jar, jarDir);
				}
		  }
	 }
}
