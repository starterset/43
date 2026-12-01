(() => {
    const options = document.getElementById("travel-date-options");
    const exactDates = document.getElementById("exact-travel-dates");
    const preferredMonth = document.getElementById("preferred-travel-month");
    const monthOption = options.querySelector('[value="month"]');

    function showSelectedDates() {
        const useMonth = monthOption.checked;
        exactDates.hidden = exactDates.disabled = useMonth;
        preferredMonth.hidden = preferredMonth.disabled = !useMonth;
    }

    monthOption.checked = Boolean(document.getElementById("preferredMonth").value);
    options.addEventListener("change", showSelectedDates);
    showSelectedDates();
    options.hidden = false;
})();
