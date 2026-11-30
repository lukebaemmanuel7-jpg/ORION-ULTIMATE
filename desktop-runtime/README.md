# ORION desktop runtime foundation

This folder contains a standard-library-only capability profiler and adaptive resource policy for Python 3.10+ on Windows, Linux and Termux.

## Run the read-only profile

From this directory:

```powershell
py -3 -c "from orion_platform import collect_profile; print(collect_profile().to_public_dict())"
```

On Linux / Termux:

```sh
python3 -c "from orion_platform import collect_profile; print(collect_profile().to_public_dict())"
```

The profiler does not contact the network, install software, change settings, or enumerate personal documents. It reads OS-provided resource counters and selected system metadata. GPU, battery and thermal details may remain unknown when the platform does not expose a safe standard interface.

## Run tests

Windows PowerShell:

```powershell
py -3 -m unittest discover -s tests -v
```

Linux / Termux:

```sh
python3 -m unittest discover -s tests -v
```

Run these commands with the working directory set to `desktop-runtime`.

## Current boundary

This package is a runtime foundation, not yet a Windows/Linux ORION application or background service. The node planner only returns a proposed execution target; it does not pair devices, open network connections, transfer files, or execute remote work. A remote plan explicitly requires user approval.
