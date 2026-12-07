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

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;

/**
 * Some file utility wrappers to check for function results, and to raise exceptions in case of error.
 */
final class PackrFileUtils {

	 private PackrFileUtils () {
	 }

	 /**
	  * Makes the file {@code path} executable for its owner, printing a warning if that fails.
	  *
	  * @param path the path to the file to make executable
	  */
	 static void chmodX (Path path) {
		  if (!path.toFile().setExecutable(true)) {
				System.err.println("Warning! Failed setting executable flag for: " + path);
		  }
	 }

	 /**
	  * Copies directories, preserving file attributes.
	  *
	  * @param sourceDirectory the directory to copy from
	  * @param targetDirectory the directory to copy into
	  *
	  * @throws IOException if an IO error occurs
	  */
	 static void copyDirectory (Path sourceDirectory, Path targetDirectory) throws IOException {
		  final Path sourcePath = sourceDirectory.toRealPath();
		  final Path targetPath = targetDirectory.toAbsolutePath();

		  Files.walkFileTree(sourcePath, new SimpleFileVisitor<>() {
				@Override public FileVisitResult preVisitDirectory (Path dir, BasicFileAttributes attrs) throws IOException {
					 Files.createDirectories(targetPath.resolve(sourcePath.relativize(dir)));
					 return FileVisitResult.CONTINUE;
				}

				@Override public FileVisitResult visitFile (Path file, BasicFileAttributes attrs) throws IOException {
					 Path target = targetPath.resolve(sourcePath.relativize(file));
					 if (attrs.isSymbolicLink()) {
						  Path linkTargetPath = Files.readSymbolicLink(file);
						  Files.createSymbolicLink(target, linkTargetPath.isAbsolute() ? sourcePath.relativize(linkTargetPath) : linkTargetPath);
					 } else {
						  Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
					 }
					 return FileVisitResult.CONTINUE;
				}
		  });
	 }

	 /**
	  * Deletes all the content of a directory and the directory itself.
	  *
	  * @param directory the directory to delete
	  *
	  * @throws IOException if an IO error occurs
	  */
	 static void deleteDirectory (Path directory) throws IOException {
		  Files.walkFileTree(directory, new SimpleFileVisitor<>() {
				@Override public FileVisitResult visitFile (Path file, BasicFileAttributes attrs) throws IOException {
					 Files.deleteIfExists(file);
					 return FileVisitResult.CONTINUE;
				}

				@Override public FileVisitResult postVisitDirectory (Path dir, IOException exc) throws IOException {
					 if (exc != null) {
						  throw exc;
					 }
					 Files.deleteIfExists(dir);
					 return FileVisitResult.CONTINUE;
				}
		  });
	 }
}
