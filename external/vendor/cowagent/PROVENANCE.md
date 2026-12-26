# CowAgent — selected source component

Imported source file: `voice/webm_opus.py`
Original repository: https://github.com/zhayujie/CowAgent
Pinned source commit: `d174b6c5be77666b5433b650ad324803958062ca`
Original file blob: `7e4b2f01129f43aaac605eaeaf3a590a34fa2f50`
Original license: MIT; see adjacent `LICENSE`.

This is a selective vendoring of one standalone source module, not a full project import.
The module remuxes WebM/Matroska Opus audio into Ogg Opus without decoding and uses only
the Python standard library. It is kept isolated from ORION CORE pending independent
review, tests, and an explicit integration decision.
