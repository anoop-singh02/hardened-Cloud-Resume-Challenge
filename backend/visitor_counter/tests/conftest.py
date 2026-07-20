import os
import sys

# Make `handler.py` importable regardless of where pytest is invoked
# from (repo root or this directory).
sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
