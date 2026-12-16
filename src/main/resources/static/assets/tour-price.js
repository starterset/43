(() => {
    const form = document.getElementById("tour-price-form");
    const date = form.elements.namedItem("date");
    const month = form.elements.namedItem("month");

    date.addEventListener("change", () => {
        month.value = "";
    });
    month.addEventListener("change", () => {
        date.value = "";
    });
})();
