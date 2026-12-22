import unittest

from orion_calculator import calculate_simple


class LocalCalculatorTests(unittest.TestCase):
    def test_percentage_in_french(self):
        result = calculate_simple("25% de 200")
        self.assertEqual("50", result["result"])
        self.assertTrue(result["verified"])

    def test_basic_arithmetic(self):
        self.assertEqual("14", calculate_simple("2 + 3 * 4")["result"])
        self.assertEqual("2", calculate_simple("(8 - 4) / 2")["result"])

    def test_rejects_non_arithmetic_or_unsafe_expressions(self):
        self.assertIsNone(calculate_simple("Quelle est la vitesse de la lumière ?"))
        self.assertIsNone(calculate_simple("__import__('os').system('id')"))
        self.assertIsNone(calculate_simple("2 ** 1000"))
        self.assertIsNone(calculate_simple("4 / 0"))


if __name__ == "__main__":
    unittest.main()
