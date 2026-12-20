# Local patches to acestep.cpp

`native/build-android.sh` applies every `*.patch` here (with `git apply`) to
`native/acestep.cpp` before configuring. Keep each patch tiny and explain it
below, so bumping the submodule stays a one-line change.

None are needed yet: upstream builds for Android with only CMake flags.

## Candidates (not written yet)

- **`--threads N` for ace-server.** Upstream picks `hardware_concurrency() / 2`
  in `src/backend.h` and has no flag to change it. The spec's Settings screen
  wants a CPU thread count control. Either upstream a flag or carry a ~10 line
  patch here. Decide in Phase 2.
