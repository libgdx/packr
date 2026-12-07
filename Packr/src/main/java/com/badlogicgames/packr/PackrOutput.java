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

import java.nio.file.Path;

/**
 * Describes the output folders of a bundle.
 *
 * @param executableFolder the folder for the launcher executable
 * @param resourcesFolder the folder for the classpath, the JRE, the launcher configuration and resources. On macOS it's Contents/Resources in the app
 * 	bundle, on other platforms it's the same as {@code executableFolder}.
 */
record PackrOutput(Path executableFolder, Path resourcesFolder) {
}
