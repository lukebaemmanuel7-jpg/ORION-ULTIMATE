"""Focused regression checks for the vendored filetype signature recognizer.

Run with pytest from the repository root; this test adds the isolated package root.
"""
from __future__ import annotations

import io
import pathlib
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))

import filetype


def test_identifies_jpeg_bytes_and_metadata():
    kind = filetype.guess(b"\xff\xd8\xff\x00sample")
    assert kind is not None
    assert kind.mime == "image/jpeg"
    assert kind.extension == "jpg"


def test_identifies_pdf_and_zip_signatures():
    assert filetype.guess_mime(b"%PDF-1.7 sample") == "application/pdf"
    assert filetype.guess_extension(b"PK\x03\x04payload") == "zip"


def test_identifies_png_and_image_category():
    png_header = bytes.fromhex("89504e470d0a1a0a") + b"payload"
    assert filetype.is_image(png_header)
    assert filetype.guess_mime(png_header) == "image/png"


def test_unknown_header_returns_none():
    assert filetype.guess(b"not a recognized signature") is None


def test_memoryview_input():
    kind = filetype.guess(memoryview(b"\xff\xd8\xffdata"))
    assert kind is not None and kind.extension == "jpg"


def test_seekable_stream_position_is_restored():
    stream = io.BytesIO(b"\xff\xd8\xffdata")
    stream.seek(2)
    kind = filetype.guess(stream)
    assert kind is not None and kind.mime == "image/jpeg"
    assert stream.tell() == 2


def test_type_lookup_requires_known_value():
    assert filetype.get_type(ext="pdf").mime == "application/pdf"
    assert filetype.get_type(mime="image/jpeg").extension == "jpg"


def test_unsupported_input_type_raises():
    try:
        filetype.guess(object())
    except TypeError:
        return
    raise AssertionError("unsupported input should raise TypeError")
