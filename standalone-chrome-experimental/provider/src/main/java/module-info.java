// SPDX-FileCopyrightText: 2026 Hitesh Soliwal and Contributors to the Synexia Project
// SPDX-License-Identifier: Apache-2.0
/**
 * EXPERIMENTAL, opt-in providers for Chrome's own on-device model. Never part of the default
 * runtime: they become selectable only when this module is on the module path.
 */
module io.synexia.chromellm.chrome.experimental {
    requires io.synexia.chromellm.standalone;
    requires java.net.http;
    provides io.synexia.chromellm.standalone.ModelBackendProvider
            with io.synexia.chromellm.chrome.experimental.ChromeMlProvider,
                 io.synexia.chromellm.chrome.experimental.ChatBridgeProvider;
}
