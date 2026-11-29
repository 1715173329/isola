# libsu starts the RootService in the root process by class name and calls its
# no-argument constructor by reflection.
-keep class io.github.nongfsq.isola.root.IsolaRootService { <init>(); }
