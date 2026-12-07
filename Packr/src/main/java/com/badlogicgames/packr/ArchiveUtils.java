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

import org.apache.commons.compress.archivers.ArchiveEntry;
import org.apache.commons.compress.archivers.ArchiveException;
import org.apache.commons.compress.archivers.ArchiveInputStream;
import org.apache.commons.compress.archivers.ArchiveOutputStream;
import org.apache.commons.compress.archivers.ArchiveStreamFactory;
import org.apache.commons.compress.archivers.jar.JarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.archivers.tar.TarConstants;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.compressors.CompressorException;
import org.apache.commons.compress.compressors.CompressorStreamFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.attribute.PosixFilePermission.GROUP_EXECUTE;
import static java.nio.file.attribute.PosixFilePermission.GROUP_READ;
import static java.nio.file.attribute.PosixFilePermission.GROUP_WRITE;
import static java.nio.file.attribute.PosixFilePermission.OTHERS_EXECUTE;
import static java.nio.file.attribute.PosixFilePermission.OTHERS_READ;
import static java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE;
import static java.nio.file.attribute.PosixFilePermission.OWNER_EXECUTE;
import static java.nio.file.attribute.PosixFilePermission.OWNER_READ;
import static java.nio.file.attribute.PosixFilePermission.OWNER_WRITE;
import static org.apache.commons.compress.archivers.tar.TarArchiveOutputStream.LONGFILE_GNU;

/**
 * Utility functions for working with archives.
 */
@SuppressWarnings("OctalInteger") public class ArchiveUtils {
	 public static final int DEFAULT_FILE_MODE = 00644;
	 public static final int DEFAULT_DIRECTORY_MODE = 00755;
	 public static final int DEFAULT_LINK_MODE = 00777;
	 public static final int ZIP_LINK_FLAG = 0120000;
	 public static final int OWNER_READ_BIT_MASK = 00400;
	 public static final int OWNER_WRITE_BIT_MASK = 00200;
	 public static final int OWNER_EXECUTE_BIT_MASK = 00100;
	 public static final int GROUP_READ_BIT_MASK = 00040;
	 public static final int GROUP_WRITE_BIT_MASK = 00020;
	 public static final int GROUP_EXECUTE_BIT_MASK = 00010;
	 public static final int OTHERS_READ_BIT_MASK = 00004;
	 public static final int OTHERS_WRITE_BIT_MASK = 00002;
	 public static final int OTHERS_EXECUTE_BIT_MASK = 00001;
	 private static final Logger LOG = LoggerFactory.getLogger(MethodHandles.lookup().lookupClass());

	 /**
	  * The Unix mode bit of each POSIX permission.
	  */
	 private static final Map<PosixFilePermission, Integer> PERMISSION_BIT_MASKS = Map.of(
		 OWNER_READ, OWNER_READ_BIT_MASK, OWNER_WRITE, OWNER_WRITE_BIT_MASK, OWNER_EXECUTE, OWNER_EXECUTE_BIT_MASK,
		 GROUP_READ, GROUP_READ_BIT_MASK, GROUP_WRITE, GROUP_WRITE_BIT_MASK, GROUP_EXECUTE, GROUP_EXECUTE_BIT_MASK,
		 OTHERS_READ, OTHERS_READ_BIT_MASK, OTHERS_WRITE, OTHERS_WRITE_BIT_MASK, OTHERS_EXECUTE, OTHERS_EXECUTE_BIT_MASK);

	 /**
	  * No need for an instance, everything is static.
	  */
	 private ArchiveUtils () {
	 }

	 /**
	  * Extracts an archive into {@code extractToDirectory}.
	  *
	  * @param archivePath the archive to extract
	  * @param extractToDirectory the directory to extract into
	  *
	  * @throws IOException if an IO error occurs, or an entry would be extracted outside of {@code extractToDirectory}
	  * @throws CompressorException if a compression exception occurs
	  * @throws ArchiveException if an archive exception occurs
	  */
	 public static void extractArchive (Path archivePath, Path extractToDirectory) throws IOException, CompressorException, ArchiveException {
		  try (InputStream jdkInputStream = new BufferedInputStream(Files.newInputStream(archivePath))) {
				String compressorType = null;
				try {
					 compressorType = CompressorStreamFactory.detect(jdkInputStream);
				} catch (CompressorException exception) {
					 LOG.debug("Didn't detect any compression for archive {}: {}", archivePath, exception.getMessage());
				}
				InputStream decompressedJdkInputStream = jdkInputStream;
				if (compressorType != null) {
					 decompressedJdkInputStream = new BufferedInputStream(
						 CompressorStreamFactory.getSingleton().createCompressorInputStream(compressorType, jdkInputStream));
				}

				switch (ArchiveStreamFactory.detect(decompressedJdkInputStream)) {
					 case ArchiveStreamFactory.ZIP -> {
						  if (compressorType != null) {
								LOG.error("Cannot extract Zip archives that are wrapped in additional compression");
						  } else {
								extractZipArchive(archivePath, extractToDirectory);
						  }
					 }
					 case ArchiveStreamFactory.JAR -> extractJarArchive(decompressedJdkInputStream, extractToDirectory);
					 case ArchiveStreamFactory.TAR -> extractTarArchive(decompressedJdkInputStream, extractToDirectory);
					 default -> {
						  LOG.error("No special handling for archive type {}. Permissions and links will not be properly handled.", archivePath);
						  extractGenericArchive(decompressedJdkInputStream, extractToDirectory);
					 }
				}
		  }
	 }

	 /**
	  * Extracts an archive using {@link ArchiveStreamFactory#createArchiveInputStream(InputStream)} with no special handling of symbolic links or file
	  * permissions.
	  *
	  * @param inputStream the archive input stream
	  * @param extractToDirectory the directory to extract the archive into
	  *
	  * @throws ArchiveException if an archive error occurs
	  * @throws IOException if an IO error occurs
	  */
	 private static void extractGenericArchive (InputStream inputStream, Path extractToDirectory) throws ArchiveException, IOException {
		  final ArchiveInputStream<? extends ArchiveEntry> archiveInputStream = new ArchiveStreamFactory().createArchiveInputStream(inputStream);

		  ArchiveEntry entry;
		  while ((entry = archiveInputStream.getNextEntry()) != null) {
				if (!archiveInputStream.canReadEntryData(entry)) {
					 LOG.error("Failed to read archive entry {}", entry);
					 continue;
				}

				Path entryExtractPath = resolveEntryPath(extractToDirectory, entry);
				if (entry.isDirectory()) {
					 Files.createDirectories(entryExtractPath);
				} else {
					 Files.createDirectories(entryExtractPath.getParent());
					 Files.copy(archiveInputStream, entryExtractPath, StandardCopyOption.REPLACE_EXISTING);
				}
				Files.setLastModifiedTime(entryExtractPath, FileTime.fromMillis(entry.getLastModifiedDate().getTime()));
		  }
	 }

	 /**
	  * Extracts a TAR archive. If the current platform supports POSIX permissions, the archive entry permissions are applied to the create file or directory.
	  * Symbolic and "hard" links are also support.
	  *
	  * @param inputStream the archive input stream
	  * @param extractToDirectory the directory to extract the archive into
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static void extractTarArchive (InputStream inputStream, Path extractToDirectory) throws IOException {
		  final TarArchiveInputStream archiveInputStream = new TarArchiveInputStream(inputStream);

		  TarArchiveEntry entry;
		  while ((entry = archiveInputStream.getNextEntry()) != null) {
				if (!archiveInputStream.canReadEntryData(entry)) {
					 LOG.error("Failed to read archive entry {}", entry);
					 continue;
				}

				Path entryExtractPath = resolveEntryPath(extractToDirectory, entry);

				if (entry.isLink()) {
					 Files.deleteIfExists(entryExtractPath);
					 Files.createLink(entryExtractPath, Path.of(entry.getLinkName()));
				} else if (entry.isSymbolicLink()) {
					 Files.deleteIfExists(entryExtractPath);
					 Files.createSymbolicLink(entryExtractPath, Path.of(entry.getLinkName()));
				} else if (entry.isDirectory()) {
					 Files.createDirectories(entryExtractPath);
				} else {
					 Files.createDirectories(entryExtractPath.getParent());
					 Files.copy(archiveInputStream, entryExtractPath, StandardCopyOption.REPLACE_EXISTING);
				}
				setLastModifiedTime(entryExtractPath, FileTime.fromMillis(entry.getLastModifiedDate().getTime()));
				setPosixPermissions(entryExtractPath, getPosixFilePermissions(entry.getMode(), entry.isSymbolicLink(), entry.isDirectory()));
		  }
	 }

	 /**
	  * Converts a Unix mode into POSIX permissions, using a default mode if {@code mode} is 0.
	  */
	 private static Set<PosixFilePermission> getPosixFilePermissions (int mode, boolean isSymbolicLink, boolean isDirectory) {
		  if (mode == 0) {
				mode = isSymbolicLink ? DEFAULT_LINK_MODE : isDirectory ? DEFAULT_DIRECTORY_MODE : DEFAULT_FILE_MODE;
		  }
		  return getPosixFilePermissions(mode);
	 }

	 /**
	  * Converts a bit masked integer into a set of {@link PosixFilePermission}s.
	  *
	  * @param mode the permissions bit mask
	  *
	  * @return a set of permission enums based on {@code mode}
	  *
	  * @see #OWNER_READ_BIT_MASK
	  */
	 private static Set<PosixFilePermission> getPosixFilePermissions (final int mode) {
		  Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
		  PERMISSION_BIT_MASKS.forEach((permission, bitMask) -> {
				if ((mode & bitMask) != 0) {
					 permissions.add(permission);
				}
		  });
		  return permissions;
	 }

	 /**
	  * If the current platform supports POSIX permissions, they are applied to {@code path}.
	  *
	  * @param path the path to apply {@code permissions} on if the current platform supports POSIX permissions
	  * @param permissions the permissions to apply to {@code path} if the current platform supports POSIX permissions
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static void setPosixPermissions (Path path, Set<PosixFilePermission> permissions) throws IOException {
		  if (Files.isSymbolicLink(path)) {
				return;
		  }
		  final PosixFileAttributeView posixFileAttributeView = Files.getFileAttributeView(path, PosixFileAttributeView.class, NOFOLLOW_LINKS);
		  if (posixFileAttributeView != null) {
				posixFileAttributeView.setPermissions(permissions);
		  }
	 }

	 /**
	  * Extracts a JAR archive. If the current platform supports POSIX permissions, the archive entry permissions are applied to the created file or directory.
	  * Symbolic links are also supported.
	  *
	  * @param inputStream the archive input stream
	  * @param extractToDirectory the directory to extract the archive into
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static void extractJarArchive (InputStream inputStream, Path extractToDirectory) throws IOException {
		  final JarArchiveInputStream archiveInputStream = new JarArchiveInputStream(inputStream);

		  ZipArchiveEntry entry;
		  while ((entry = archiveInputStream.getNextEntry()) != null) {
				if (!archiveInputStream.canReadEntryData(entry)) {
					 LOG.error("Failed to read archive entry {}", entry);
					 continue;
				}
				extractZipEntry(extractToDirectory, archiveInputStream, entry);
		  }
	 }

	 /**
	  * Extracts a {@link ZipArchiveEntry}, creating files and directories that match the date modified, POSIX permissions, and symbolic link properties of the
	  * archive entry.
	  *
	  * @param extractToDirectory the directory to extract to
	  * @param archiveInputStream the archive input stream
	  * @param entry the entry to extract
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static void extractZipEntry (Path extractToDirectory, InputStream archiveInputStream, ZipArchiveEntry entry) throws IOException {
		  Path entryExtractPath = resolveEntryPath(extractToDirectory, entry);

		  if (entry.isUnixSymlink()) {
				// The content of a symbolic link entry is the link target
				Path linkTarget = Path.of(new String(archiveInputStream.readAllBytes(), StandardCharsets.UTF_8));
				Files.deleteIfExists(entryExtractPath);
				Files.createSymbolicLink(entryExtractPath, linkTarget);
		  } else if (entry.isDirectory()) {
				Files.createDirectories(entryExtractPath);
		  } else {
				Files.createDirectories(entryExtractPath.getParent());
				Files.copy(archiveInputStream, entryExtractPath, StandardCopyOption.REPLACE_EXISTING);
		  }
		  setLastModifiedTime(entryExtractPath, entry.getLastModifiedTime());
		  setPosixPermissions(entryExtractPath, getPosixFilePermissions(entry.getUnixMode(), entry.isUnixSymlink(), entry.isDirectory()));
	 }

	 private static void setLastModifiedTime (Path path, FileTime lastModifiedTime) throws IOException {
		  if (Files.isSymbolicLink(path)) {
				return;
		  }
		  BasicFileAttributeView pathAttributeView = Files.getFileAttributeView(path, BasicFileAttributeView.class, NOFOLLOW_LINKS);
		  final BasicFileAttributes fileAttributes = pathAttributeView.readAttributes();
		  pathAttributeView.setTimes(lastModifiedTime, fileAttributes.lastAccessTime(), fileAttributes.creationTime());
	 }

	 /**
	  * Resolves where {@code entry} is extracted to, refusing entries that would end up outside of {@code extractToDirectory}, like "../evil" ("Zip Slip").
	  *
	  * @throws IOException if the entry is an absolute path or outside of {@code extractToDirectory}
	  */
	 private static Path resolveEntryPath (Path extractToDirectory, ArchiveEntry entry) throws IOException {
		  Path entryAsPath = Path.of(entry.getName());
		  if (entryAsPath.isAbsolute()) {
				throw new IOException("Archive contained an absolute path as an entry");
		  }
		  Path normalizedExtractToDirectory = extractToDirectory.toAbsolutePath().normalize();
		  Path entryExtractPath = normalizedExtractToDirectory.resolve(entryAsPath).normalize();
		  if (!entryExtractPath.startsWith(normalizedExtractToDirectory)) {
				throw new IOException("Archive entry '" + entry.getName() + "' would be extracted outside of " + extractToDirectory);
		  }
		  return extractToDirectory.resolve(entryAsPath);
	 }

	 /**
	  * Extracts a Zip archive. If the current platform supports POSIX permissions, the archive entry permissions are applied to the created file or directory.
	  * Symbolic links are also supported.
	  *
	  * @param archivePath the Zip archive path
	  * @param extractToDirectory the directory to extract the archive into
	  *
	  * @throws IOException if an IO error occurs
	  */
	 private static void extractZipArchive (Path archivePath, Path extractToDirectory) throws IOException {
		  try (ZipFile zipFile = ZipFile.builder().setPath(archivePath).get()) {
				for (ZipArchiveEntry entry : Collections.list(zipFile.getEntries())) {
					 try (InputStream entryInputStream = zipFile.getInputStream(entry)) {
						  extractZipEntry(extractToDirectory, entryInputStream, entry);
					 }
				}
		  }
	 }

	 /**
	  * Creates a new archive from the contents in {@code directoryToArchive}.
	  *
	  * @param archiveType the type of archive to create
	  * @param directoryToArchive the directory to archive the contents of
	  * @param archiveFile the file to write the archive to
	  *
	  * @throws IOException if an IO error occurs
	  * @throws ArchiveException if an archive error occurs
	  */
	 public static void createArchive (ArchiveType archiveType, Path directoryToArchive, Path archiveFile) throws IOException, ArchiveException {
		  try (OutputStream fileOutputStream = new BufferedOutputStream(Files.newOutputStream(archiveFile))) {
				switch (archiveType) {
					 case ZIP -> {
						  try (ZipArchiveOutputStream zipOutputStream = new ZipArchiveOutputStream(fileOutputStream)) {
								writeArchive(zipOutputStream, directoryToArchive, ArchiveUtils::putZipEntry);
						  }
					 }
					 case TAR -> {
						  try (TarArchiveOutputStream tarOutputStream = new TarArchiveOutputStream(fileOutputStream)) {
								tarOutputStream.setLongFileMode(LONGFILE_GNU);
								writeArchive(tarOutputStream, directoryToArchive, ArchiveUtils::putTarEntry);
						  }
					 }
				}
		  }
	 }

	 /**
	  * Writes the archive entry for a file or symbolic link and its content.
	  */
	 @FunctionalInterface private interface EntryWriter<E extends ArchiveEntry> {
		  void putEntry (ArchiveOutputStream<E> archiveOutputStream, Path directoryToArchive, Path fileToArchive) throws IOException;
	 }

	 private static <E extends ArchiveEntry> void writeArchive (ArchiveOutputStream<E> archiveOutputStream, Path directoryToArchive,
		 EntryWriter<E> entryWriter) throws IOException {
		  Files.walkFileTree(directoryToArchive, new SimpleFileVisitor<>() {
				@Override public FileVisitResult visitFile (Path file, BasicFileAttributes attrs) throws IOException {
					 entryWriter.putEntry(archiveOutputStream, directoryToArchive, file);
					 archiveOutputStream.closeArchiveEntry();
					 return FileVisitResult.CONTINUE;
				}

				@Override public FileVisitResult preVisitDirectory (Path dir, BasicFileAttributes attrs) throws IOException {
					 if (Files.isSameFile(dir, directoryToArchive)) {
						  return FileVisitResult.CONTINUE;
					 }
					 archiveOutputStream.putArchiveEntry(archiveOutputStream.createArchiveEntry(dir.toFile(), getRelativePathString(dir, directoryToArchive)));
					 archiveOutputStream.closeArchiveEntry();
					 return FileVisitResult.CONTINUE;
				}
		  });
		  archiveOutputStream.finish();
	 }

	 private static void putZipEntry (ArchiveOutputStream<ZipArchiveEntry> archiveOutputStream, Path directoryToArchive, Path fileToArchive)
		 throws IOException {
		  ZipArchiveEntry entry = new ZipArchiveEntry(fileToArchive.toFile(), getRelativePathString(fileToArchive, directoryToArchive));
		  boolean isSymbolicLink = Files.isSymbolicLink(fileToArchive);
		  entry.setUnixMode(getUnixMode(fileToArchive) | (isSymbolicLink ? ZIP_LINK_FLAG : 0));
		  archiveOutputStream.putArchiveEntry(entry);
		  if (isSymbolicLink) {
				archiveOutputStream.write(getRelativePathString(Files.readSymbolicLink(fileToArchive), directoryToArchive).getBytes(StandardCharsets.UTF_8));
		  } else {
				Files.copy(fileToArchive, archiveOutputStream);
		  }
	 }

	 private static void putTarEntry (ArchiveOutputStream<TarArchiveEntry> archiveOutputStream, Path directoryToArchive, Path fileToArchive)
		 throws IOException {
		  boolean isSymbolicLink = Files.isSymbolicLink(fileToArchive);
		  TarArchiveEntry entry;
		  if (isSymbolicLink) {
				entry = new TarArchiveEntry(getRelativePathString(fileToArchive, directoryToArchive), TarConstants.LF_SYMLINK);
				entry.setLinkName(getRelativePathString(Files.readSymbolicLink(fileToArchive), directoryToArchive));
		  } else {
				entry = new TarArchiveEntry(fileToArchive.toFile(), getRelativePathString(fileToArchive, directoryToArchive));
		  }
		  entry.setMode(getUnixMode(fileToArchive));
		  archiveOutputStream.putArchiveEntry(entry);
		  if (!isSymbolicLink) {
				Files.copy(fileToArchive, archiveOutputStream);
		  }
	 }

	 private static int getUnixMode (Path file) throws IOException {
		  PosixFileAttributeView fileAttributeView = Files.getFileAttributeView(file, PosixFileAttributeView.class, NOFOLLOW_LINKS);
		  if (fileAttributeView == null) {
				return Files.isSymbolicLink(file) ? DEFAULT_LINK_MODE : Files.isDirectory(file) ? DEFAULT_DIRECTORY_MODE : DEFAULT_FILE_MODE;
		  }
		  Set<PosixFilePermission> permissions = fileAttributeView.readAttributes().permissions();
		  int mode = 0;
		  for (PosixFilePermission permission : permissions) {
				mode |= PERMISSION_BIT_MASKS.get(permission);
		  }
		  LOG.trace("Unix mode of file={}, mode={}, permissions={}", file, Integer.toOctalString(mode), permissions);
		  return mode;
	 }

	 /**
	  * Creates a relative path string and replaces all backslashes with forward slash.
	  *
	  * @param path the path to make relative to {@code rootDirectory}
	  * @param rootDirectory the root directory to use to generate the relative entry name
	  *
	  * @return the entry name ({@code path} relative to {@code rootDirectory} with backslashes replaced)
	  */
	 private static String getRelativePathString (Path path, Path rootDirectory) {
		  String relativePathString = rootDirectory.relativize(path).toString().replace('\\', '/');
		  LOG.trace("Creating relative path from path={}, rootDirectory={}, relativePathString={}", path, rootDirectory, relativePathString);
		  return relativePathString;
	 }

	 /**
	  * Archive types available for creation.
	  */
	 public enum ArchiveType {
		  /**
			* A Zip archive.
			*/
		  ZIP(ArchiveStreamFactory.ZIP),

		  /**
			* A TAR archive.
			*/
		  TAR(ArchiveStreamFactory.TAR);

		  private final String commonsCompressName;

		  /**
			* Create a new ArchiveType enum with the given name that maps into {@link ArchiveStreamFactory}.
			*
			* @param commonsCompressName the matching name from {@link ArchiveStreamFactory}
			*/
		  ArchiveType (final String commonsCompressName) {
				this.commonsCompressName = commonsCompressName;
		  }

		  /**
			* The archive name to use in {@link ArchiveStreamFactory}.
			*
			* @return the archive name
			*/
		  public String getCommonsCompressName () {
				return commonsCompressName;
		  }
	 }
}
