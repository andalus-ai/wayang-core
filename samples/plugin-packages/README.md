# Plugin package samples

The `acme-csv-tools` directory is a complete unpacked v1 package envelope:
the package index, embedded v1 plugin manifest, and payload file are all
present. The index inventories every file except itself.

Use the publisher testkit in `wayang-core-plugin-package-testkit` to build a
deterministic ZIP archive from the same inputs and validate it with the host
validator. The checked-in directory is source material for the sample package,
not an executable plugin or a signed/publisher-trusted artifact.
