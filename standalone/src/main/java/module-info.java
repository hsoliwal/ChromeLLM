// SPDX-License-Identifier: MIT
module io.synexia.chromellm.standalone {
    requires java.net.http;
    exports io.synexia.chromellm.standalone;
    // Separately packaged providers only; this module provides none.
    uses io.synexia.chromellm.standalone.ModelBackendProvider;
}
