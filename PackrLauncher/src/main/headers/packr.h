/*******************************************************************************
 * Copyright 2015 See AUTHORS file.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 ******************************************************************************/
#pragma once

#include <functional>
#include <jni.h>
#include <dropt.h>
#include <string>
#include <vector>

#if !defined(JNI_VERSION_1_8)
# define JNI_VERSION_1_8 0x00010008
#endif
// Newer JNI versions, defined here in case the jni.h used for compiling is older than the JRE being launched
#if !defined(JNI_VERSION_9)
# define JNI_VERSION_9 0x00090000
#endif
#if !defined(JNI_VERSION_10)
# define JNI_VERSION_10 0x000a0000
#endif
#if !defined(JNI_VERSION_19)
# define JNI_VERSION_19 0x00130000
#endif
#if !defined(JNI_VERSION_20)
# define JNI_VERSION_20 0x00140000
#endif
#if !defined(JNI_VERSION_21)
# define JNI_VERSION_21 0x00150000
#endif
#if !defined(JNI_VERSION_24)
# define JNI_VERSION_24 0x00180000
#endif

typedef jint(JNICALL *GetDefaultJavaVMInitArgs)(void*);
typedef jint(JNICALL *CreateJavaVM)(JavaVM**, void**, void*);

typedef std::function<void* (void*)> LaunchJavaVMDelegate;
typedef std::function<void (LaunchJavaVMDelegate delegate, const JavaVMInitArgs& args)> LaunchJavaVMCallback;

#define defaultLaunchVMDelegate \
	[](LaunchJavaVMDelegate delegate, const JavaVMInitArgs&) { delegate(nullptr); }

extern "C" {
	/* configuration */
	extern bool verbose;

	/* platform-dependent constants */
	extern const char __CLASS_PATH_DELIM;

	/* platform-dependent functions */
	bool loadJNIFunctions(const dropt_char* jrePath, GetDefaultJavaVMInitArgs* getDefaultJavaVMInitArgs, CreateJavaVM* createJavaVM);
	const dropt_char* getExecutablePath(const dropt_char* argv0);

	bool changeWorkingDir(const dropt_char* directory);

	/* entry point for all platforms - called from main()/WinMain() */
	bool setCmdLineArguments(int argc, dropt_char** argv);
	void launchJavaVM(const LaunchJavaVMCallback& callback);

	bool isZgcSupported();
}

/* Java runtime version handling, shared by all platforms */

/**
 * Parses the major Java version from the content of a JRE's "release" file, e.g. 8 for JAVA_VERSION="1.8.0_332" or 21 for JAVA_VERSION="21.0.5".
 * Returns 0 if the version can't be found.
 */
int parseJavaMajorVersion(const std::string &releaseFileContent);

/**
 * Returns the highest JNI version supported by the given major Java version, or JNI_VERSION_1_6 if the Java version is unknown (0).
 */
jint getJniVersionForJavaMajorVersion(int javaMajorVersion);

/**
 * Returns the VM options needed to enable ZGC for the given major Java version, or for an unknown Java version (0).
 */
std::vector<std::string> getZgcVmOptions(int javaMajorVersion);
