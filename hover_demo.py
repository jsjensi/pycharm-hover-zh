"""将鼠标停在末尾的两个调用处即可测试，无需安装第三方 Python 包。"""


class BatchLoader:
    """Loads batches of images from a directory."""

    def __init__(self, directory: str):
        self.directory = directory


def squared_distance(x: float, y: float) -> float:
    """Return the squared distance between two numbers.

    The result is always non-negative for finite real inputs.

    >>> squared_distance(5, 3)
    4
    """
    return (x - y) ** 2


loader = BatchLoader("images")
distance = squared_distance(5, 3)
