"""Small deterministic arithmetic engine; no eval, imports or dynamic execution."""
from __future__ import annotations

import ast
import operator
import re
from decimal import Decimal, InvalidOperation, localcontext

_BINARY = {
    ast.Add: operator.add,
    ast.Sub: operator.sub,
    ast.Mult: operator.mul,
    ast.Div: operator.truediv,
    ast.Mod: operator.mod,
    ast.Pow: operator.pow,
}
_UNARY = {ast.UAdd: operator.pos, ast.USub: operator.neg}
_NUMBER = r"(?:\d+(?:[.,]\d+)?|[.,]\d+)"


def _format(value: Decimal) -> str:
    if not value.is_finite():
        raise ValueError("Résultat non fini.")
    if abs(value) > Decimal("1e100"):
        raise ValueError("Résultat hors limites.")
    normalized = value.normalize()
    if normalized == normalized.to_integral_value():
        return format(normalized, "f")
    return format(normalized, ".12g")


def _evaluate(node):
    if isinstance(node, ast.Expression):
        return _evaluate(node.body)
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)) and not isinstance(node.value, bool):
        return Decimal(str(node.value))
    if isinstance(node, ast.UnaryOp) and type(node.op) in _UNARY:
        return _UNARY[type(node.op)](_evaluate(node.operand))
    if isinstance(node, ast.BinOp) and type(node.op) in _BINARY:
        left, right = _evaluate(node.left), _evaluate(node.right)
        if isinstance(node.op, ast.Pow):
            if right != right.to_integral_value() or abs(right) > 12:
                raise ValueError("Exposant hors limites.")
        if isinstance(node.op, (ast.Div, ast.Mod)) and right == 0:
            raise ZeroDivisionError
        result = _BINARY[type(node.op)](left, right)
        if not result.is_finite() or abs(result) > Decimal("1e100"):
            raise ValueError("Résultat hors limites.")
        return result
    raise ValueError("Expression non prise en charge.")


def calculate_simple(request: str) -> dict | None:
    """Recognize only unambiguous arithmetic or a simple percentage."""
    text = str(request).strip().casefold()
    percent = re.fullmatch(
        rf"(?:combien\s+(?:font|fait)\s+|calcule(?:\s+)?)*(?P<p>{_NUMBER})\s*%\s*(?:de|of)\s*(?P<n>{_NUMBER})\??",
        text,
    )
    if percent:
        p = Decimal(percent.group("p").replace(",", "."))
        n = Decimal(percent.group("n").replace(",", "."))
        result = (p / Decimal(100)) * n
        return {"expression": f"{_format(p)} % de {_format(n)}",
                "result": _format(result), "method": "percentage", "verified": True}

    cleaned = re.sub(r"^(?:combien\s+(?:font|fait)\s+|calcule(?:\s+)?|what\s+is\s+)", "", text)
    cleaned = cleaned.rstrip(" ?=")
    cleaned = cleaned.replace(",", ".").replace("×", "*").replace("÷", "/").replace("−", "-")
    if not cleaned or len(cleaned) > 120 or not re.fullmatch(r"[0-9.e+\-*/%() \t]+", cleaned):
        return None
    if not re.search(r"\d", cleaned) or not re.search(r"[+\-*/%]", cleaned):
        return None
    try:
        tree = ast.parse(cleaned, mode="eval")
        with localcontext() as ctx:
            ctx.prec = 40
            result = _evaluate(tree)
        return {"expression": cleaned, "result": _format(result),
                "method": "decimal_ast", "verified": True}
    except (SyntaxError, ValueError, InvalidOperation, ArithmeticError, ZeroDivisionError):
        return None
