package xyz.agartha.helper;

/** One way to reach the Agartha server. All routes lead to the same server and need the same Tailscale access. */
record Route(String name, String address) {}
