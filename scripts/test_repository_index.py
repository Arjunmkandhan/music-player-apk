import unittest
import repository_index as ri

class IndexTests(unittest.TestCase):
    def test_path_boundaries(self):
        self.assertTrue(ri.covered("a/b.kt",["a/"]))
        self.assertFalse(ri.covered("ab/b.kt",["a/"]))
    def test_blob(self):
        self.assertEqual(ri.blob(b""),"e69de29bb2d1d6434b8b29ae775ad8c2e48c5391")
    def test_python_ast(self):
        rows,_,_,error=ri.python_symbols(b"class A:\n    def method(self): pass\n")
        self.assertFalse(error)
        self.assertIn("A.method",[r["qualified"] for r in rows])
    def test_kotlin(self):
        rows,_,_,error=ri.kotlin_symbols(b"class Example {\n fun hello(x: Int): Int = x\n}\n")
        self.assertIn("hello",[r["name"] for r in rows])
        if ri.PARSER:
            self.assertIn("Example.hello",[r["qualified"] for r in rows])
            self.assertFalse(error)
    def test_alias(self):
        self.assertEqual(ri.feature_matches(ri.features(),"local-sync")[0]["id"],"local-sync")
    def test_dependencies(self):
        a=dict(path="a",package="p",symbols=[dict(name="A",qualified="A")],imports=[],references=[])
        b=dict(path="b",package="q",symbols=[],imports=["p.A"],references=["A"])
        self.assertEqual(ri.graph([a,b])["b"],{"a"})
    def test_inventory_coverage(self):
        self.assertEqual(ri.validate(ri.tracked(),ri.features()),[])

if __name__=="__main__":
    unittest.main()
